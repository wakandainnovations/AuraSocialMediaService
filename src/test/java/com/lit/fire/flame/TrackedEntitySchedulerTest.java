package com.lit.fire.flame;

import junit.framework.TestCase;

import java.time.LocalDate;
import java.time.ZonedDateTime;

import static com.lit.fire.flame.TrackedEntityScheduler.PollResult;

public class TrackedEntitySchedulerTest extends TestCase {

    private static final long H = 3600;
    // Defaults from application.properties: base 4h, max 24h, busy at >= 10 new items,
    // Monday-Thursday polled every 24h.
    private final TrackedEntityScheduler scheduler = new TrackedEntityScheduler("test", 0);

    private static ZonedDateTime ist(String localDateTime) {
        return java.time.LocalDateTime.parse(localDateTime).atZone(TrackedReleaseSource.IST);
    }

    public void testQuietPollsBackOffUpToMax() {
        assertEquals(8 * H, scheduler.nextInterval(4 * H, PollResult.of(0)));
        assertEquals(16 * H, scheduler.nextInterval(8 * H, PollResult.of(9)));
        assertEquals(24 * H, scheduler.nextInterval(16 * H, PollResult.of(3)));
        assertEquals(24 * H, scheduler.nextInterval(24 * H, PollResult.of(0)));
    }

    public void testBusyPollResetsToBase() {
        assertEquals(4 * H, scheduler.nextInterval(24 * H, PollResult.of(10)));
        assertEquals(4 * H, scheduler.nextInterval(4 * H, PollResult.of(500)));
    }

    public void testCappedPollBacksOff() {
        assertEquals(8 * H, scheduler.nextInterval(4 * H, PollResult.of(1000, true)));
    }

    public void testWeekendKeepsAdaptiveInterval() {
        // 2026-11-21 is a Saturday.
        assertEquals(4 * H, scheduler.nextDelay(4 * H, null, ist("2026-11-21T10:00")));
    }

    public void testMondayToThursdayPollsDaily() {
        // Tuesday 10:00 -> Wednesday 10:00.
        assertEquals(24 * H, scheduler.nextDelay(4 * H, null, ist("2026-11-24T10:00")));
    }

    public void testThursdayPollStopsAtFridayMidnight() {
        // Thursday 10:00 -> Friday 00:00 rather than Friday 10:00.
        assertEquals(14 * H, scheduler.nextDelay(4 * H, null, ist("2026-11-26T10:00")));
    }

    public void testReleaseDayIsAdaptive() {
        LocalDate wednesdayRelease = LocalDate.parse("2026-11-25");
        assertEquals(4 * H, scheduler.nextDelay(4 * H, wednesdayRelease, ist("2026-11-25T10:00")));
        // The day before it waits only until release-day midnight.
        assertEquals(14 * H, scheduler.nextDelay(4 * H, wednesdayRelease, ist("2026-11-24T10:00")));
    }

    public void testReleaseDayScope() {
        LocalDate release = LocalDate.parse("2026-12-04");
        LocalDate dayBefore = release.minusDays(1);
        TrackedEntityScheduler.ReleaseDayScope only = TrackedEntityScheduler.ReleaseDayScope.RELEASE_DAY_ONLY;
        TrackedEntityScheduler.ReleaseDayScope except = TrackedEntityScheduler.ReleaseDayScope.EXCEPT_RELEASE_DAY;
        assertTrue(only.includes(release, release));
        assertFalse(only.includes(release, dayBefore));
        assertFalse(only.includes(null, release));
        assertFalse(except.includes(release, release));
        assertTrue(except.includes(release, dayBefore));
        assertTrue(except.includes(null, release));
        assertTrue(TrackedEntityScheduler.ReleaseDayScope.ALL.includes(release, release));
    }

    public void testCappedPollTightensDownToFloorWhenEnabled() {
        TrackedEntityScheduler api = new TrackedEntityScheduler("test", 0).tightenWhenCapped(H);
        assertEquals(2 * H, api.nextInterval(4 * H, PollResult.of(100, true)));
        assertEquals(1 * H, api.nextInterval(2 * H, PollResult.of(100, true)));
        assertEquals(1 * H, api.nextInterval(1 * H, PollResult.of(100, true)));
        // A capped poll after a long quiet stretch starts from the base interval.
        assertEquals(2 * H, api.nextInterval(16 * H, PollResult.of(100, true)));
        // Uncapped: back to the usual cycle, never below the base.
        assertEquals(4 * H, api.nextInterval(1 * H, PollResult.of(50)));
        assertEquals(4 * H, api.nextInterval(1 * H, PollResult.of(3)));
        assertEquals(8 * H, api.nextInterval(4 * H, PollResult.of(3)));
    }

    public void testFixedIntervalIgnoresAdaptiveAndDailyRules() {
        TrackedEntityScheduler daily = new TrackedEntityScheduler("test", 0).fixedInterval(24 * H);
        assertEquals(24 * H, daily.nextInterval(24 * H, PollResult.of(500)));
        assertEquals(24 * H, daily.nextInterval(24 * H, PollResult.of(0)));
        // Thursday 10:00 still waits the full 24h (no Friday-midnight cut).
        assertEquals(24 * H, daily.nextDelay(24 * H, null, ist("2026-11-26T10:00")));
    }
}
