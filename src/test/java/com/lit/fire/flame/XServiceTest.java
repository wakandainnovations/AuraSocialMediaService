package com.lit.fire.flame;

import junit.framework.TestCase;

public class XServiceTest extends TestCase {

    private static final long BASE_MS = 1_764_460_800_000L; // 2025-11-30T00:00:00Z

    public void testSnowflakeIdAtEncodesTimestampInTopBits() {
        long id = Long.parseLong(XService.snowflakeIdAt(BASE_MS));
        assertEquals(BASE_MS, (id >> 22) + 1288834974657L);
        assertEquals(0, id & ((1L << 22) - 1));
    }

    public void testSinceIdIsTheNewerOfSavedAndWindowFloor() {
        String floor = XService.snowflakeIdAt(BASE_MS);
        String older = XService.snowflakeIdAt(BASE_MS - 3 * 86_400_000L);
        String newer = XService.snowflakeIdAt(BASE_MS + 3_600_000L);
        assertEquals(floor, XService.maxId(older, floor));
        assertEquals(newer, XService.maxId(newer, floor));
    }
}
