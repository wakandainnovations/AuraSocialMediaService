package com.lit.fire.flame;

import com.lit.fire.api.SocialMediaScanner;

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
 * </ul>
 * A movie switches over at IST midnight: a poll that fires after it is skipped, and the next
 * hourly scan() moves the movie to the other provider. Both providers resume from the same saved
 * tweet id per movie. There is no outage failover in this mode.
 */
public class XReleaseDaySplit implements SocialMediaScanner {

    private final XService api = new XService(ReleaseDayScope.RELEASE_DAY_ONLY, false);
    private final XApifyService apify = new XApifyService(ReleaseDayScope.EXCEPT_RELEASE_DAY);

    @Override
    public void scan() {
        // Hourly resync of both providers' movie lists; one failing doesn't stop the other.
        try {
            apify.scan();
        } catch (Exception e) {
            System.err.println("[X release-day split] Apify scan failed: " + e.getMessage());
        }
        try {
            api.scan();
        } catch (Exception e) {
            System.err.println("[X release-day split] X API scan failed: " + e.getMessage());
        }
    }
}
