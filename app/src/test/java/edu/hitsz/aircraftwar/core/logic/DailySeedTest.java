package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Random;

/**
 * 每日挑战种子契约测试（S5）。
 *
 * <p>固定向量 {@code 2026-12-10 → 5498518752669403642L} 是<b>协议值</b>：
 * 服务端 {@code DailySeedUtilTest} 断言同一个数字。只要有一端改了盐、编码或哈希算法，
 * 两端测试就会同时失败——这就是"当日种子全员一致"的可验证保证。
 */
public class DailySeedTest {

    @Test
    public void seedVectorIsStable() {
        assertEquals(5498518752669403642L, DailySeed.seedFor("2026-12-10"));
        assertEquals(5498519852181031853L, DailySeed.seedFor("2026-12-11"));
        assertEquals(5499483024367155464L, DailySeed.seedFor("2026-12-09"));
    }

    @Test
    public void sameDayGivesSameRandomSequence() {
        Random first = DailySeed.randomFor("2026-12-10");
        Random second = DailySeed.randomFor("2026-12-10");
        for (int i = 0; i < 100; i++) {
            assertEquals(first.nextDouble(), second.nextDouble(), 0.0);
        }
    }

    @Test
    public void differentDaysGiveDifferentSeedsAndSequences() {
        assertNotEquals(DailySeed.seedFor("2026-12-10"), DailySeed.seedFor("2026-12-11"));

        Random first = DailySeed.randomFor("2026-12-10");
        Random second = DailySeed.randomFor("2026-12-11");
        boolean differs = false;
        for (int i = 0; i < 10 && !differs; i++) {
            differs = first.nextDouble() != second.nextDouble();
        }
        assertTrue("不同日期应生成不同的随机序列", differs);
    }

    @Test
    public void dayKeyUsesBeijingTimeAcrossMidnight() {
        // 北京时间 2026-12-10 23:59:59 仍属 12-10。
        long beforeMidnight = LocalDate.of(2026, 12, 10).atTime(LocalTime.of(23, 59, 59))
                .atZone(DailySeed.ZONE).toInstant().toEpochMilli();
        assertEquals("2026-12-10", DailySeed.dayKey(beforeMidnight));

        // 同一时刻在 UTC 还是 12-10 15:59:59，但北京时间已经 23:59:59 —— 证明按北京时间切。
        long beijingMidnight = LocalDate.of(2026, 12, 11).atStartOfDay(DailySeed.ZONE)
                .toInstant().toEpochMilli();
        assertEquals("2026-12-11", DailySeed.dayKey(beijingMidnight));
        assertEquals("2026-12-10", DailySeed.dayKey(beijingMidnight - 1));
    }

    @Test
    public void challengeDifficultyIsFixedNormal() {
        // 日榜是"同一关"的排名，难度必须固定；改这里等于换关卡，需要同步更新 docs/07。
        assertEquals(2, DailySeed.CHALLENGE_DIFFICULTY);
    }
}
