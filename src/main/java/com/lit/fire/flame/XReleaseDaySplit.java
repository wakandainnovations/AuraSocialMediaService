package com.lit.fire.flame;

import com.lit.fire.api.SocialMediaScanner;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static com.lit.fire.flame.TrackedEntityScheduler.ReleaseDayScope;

/**
 * The X scanner for x.provider=release-day-api: each tracked movie is collected through the
 * official X API (XService) on its release date (IST) and through the Apify scraper
 * (XApifyService) on every other day of its tracking window.
 *
 * <ul>
 *   <li>Release day: XService polls the movie on the adaptive polling.* cycle (4h, then 8h, 16h or
 *       24h after quiet polls); the release date is never a polling.daily.days day. Each poll
 *       reads only posts from the last x.api.lookback.hours (24).</li>
 *   <li>Every other day: XApifyService polls it exactly as under x.provider=apify.</li>
 *   <li>The likes/replies/views refresh runs on Apify only, for every movie.</li>
 *   <li>No X API credits: once an X API request is answered 402 ("credits depleted"), within
 *       x.failover.check.minutes XService stops and Apify polls release-day movies too. Every
 *       x.failover.probe.minutes a 10-post X API search (~$0.05) checks for credits; the first
 *       that succeeds hands release-day movies back to the X API.</li>
 * </ul>
 * A movie switches over at IST midnight: a poll that fires after it is skipped, and the next
 * hourly scan() moves the movie to the other provider. Both providers resume from the same saved
 * tweet id per movie. The credit-outage state is in memory; after a restart release days start on
 * the X API again and fall back after the first 402.
 */
public class XReleaseDaySplit implements SocialMediaScanner {

    private final XService api = new XService(ReleaseDayScope.RELEASE_DAY_ONLY, false);
    private final XApifyService apify = new XApifyService(ReleaseDayScope.EXCEPT_RELEASE_DAY);
    private final ScheduledExecutorService checker = Executors.newSingleThreadScheduledExecutor();
    private boolean started;
    private boolean apiOutOfCredits;
    private long nextProbeAt;

    @Override
    public synchronized void scan() {
        if (!started) {
            started = true;
            long every = Math.max(1, AppProperties.getIntProperty("x.failover.check.minutes", 10));
            checker.scheduleWithFixedDelay(this::checkSafely, every, every, TimeUnit.MINUTES);
        }
        check();
        // Hourly resync of both providers' movie lists; one failing doesn't stop the other.
        scanApify();
        if (!apiOutOfCredits) scanApi();
    }

    private void checkSafely() {
        try {
            check();
        } catch (Exception e) {
            System.err.println("[X release-day split] Credit check failed: " + e.getMessage());
        }
    }

    private synchronized void check() {
        long now = System.currentTimeMillis();
        if (!apiOutOfCredits) {
            String reason = XService.creditOutage();
            if (reason == null) return;
            System.out.println("[X release-day split] X API can't be used (" + reason
                    + "); release-day movies move to the Apify scraper.");
            api.pause();
            apiOutOfCredits = true;
            nextProbeAt = now + probeIntervalMs();
            apify.setScope(ReleaseDayScope.ALL);
            scanApify();
            return;
        }
        if (now < nextProbeAt) return;
        nextProbeAt = now + probeIntervalMs();
        System.out.println("[X release-day split] Checking whether the X API has credits again...");
        if (!XService.probeCredits()) {
            System.out.println("[X release-day split] Still no credits (" + XService.creditOutage()
                    + "); release-day movies stay on Apify.");
            return;
        }
        System.out.println("[X release-day split] X API is working again; release-day movies move back to the X API.");
        apiOutOfCredits = false;
        apify.setScope(ReleaseDayScope.EXCEPT_RELEASE_DAY);
        scanApify(); // drops release-day movies from Apify
        scanApi();
    }

    private void scanApify() {
        try {
            apify.scan();
        } catch (Exception e) {
            System.err.println("[X release-day split] Apify scan failed: " + e.getMessage());
        }
    }

    private void scanApi() {
        try {
            api.scan();
        } catch (Exception e) {
            System.err.println("[X release-day split] X API scan failed: " + e.getMessage());
        }
    }

    private static long probeIntervalMs() {
        return Math.max(10, AppProperties.getIntProperty("x.failover.probe.minutes", 60)) * 60_000L;
    }
}
