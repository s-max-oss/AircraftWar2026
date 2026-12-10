package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 跨 0 点换题的单测：同一天不变、跨天变一次、空值忽略。
 */
public class DailyDayTrackerTest {

    @Test
    public void sameDayDoesNotChange() {
        DailyDayTracker tracker = new DailyDayTracker("2026-12-10");
        assertFalse(tracker.refresh("2026-12-10"));
        assertEquals("2026-12-10", tracker.currentDay());
    }

    @Test
    public void crossingMidnightChangesOnce() {
        DailyDayTracker tracker = new DailyDayTracker("2026-12-10");
        assertTrue(tracker.refresh("2026-12-11"));
        assertEquals("2026-12-11", tracker.currentDay());
        // 第二次同一天不再触发刷新。
        assertFalse(tracker.refresh("2026-12-11"));
    }

    @Test
    public void nullOrEmptyIsIgnored() {
        DailyDayTracker tracker = new DailyDayTracker("2026-12-10");
        assertFalse(tracker.refresh(null));
        assertFalse(tracker.refresh(""));
        assertEquals("2026-12-10", tracker.currentDay());
    }
}
