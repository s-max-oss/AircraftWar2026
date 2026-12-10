package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 * 每日修正（S5 迭代 2）的确定性测试。
 *
 * <p>修正必须由日键确定性派生：同一天所有人拿到同一组，否则"同一关"就被打破了。
 * 这里验证：同一天两次抽取一致、连续多天出现多种组合、同维度倍率相乘、文案非空。
 */
public class DailyChallengeTest {

    @Test
    public void sameDayGivesSameModifiers() {
        DailyChallenge first = DailyChallenge.of("2026-12-10");
        DailyChallenge second = DailyChallenge.of("2026-12-10");

        assertSame(first.buff(), second.buff());
        assertSame(first.debuff(), second.debuff());
        assertEquals(first.bannerText(), second.bannerText());
    }

    @Test
    public void differentDaysProduceVariety() {
        Set<String> combos = new HashSet<>();
        for (int day = 9; day <= 20; day++) {
            DailyChallenge challenge = DailyChallenge.of(String.format("2026-12-%02d", day));
            combos.add(challenge.buff().id() + "+" + challenge.debuff().id());
        }
        assertTrue("连续 12 天应出现多种修正组合，而不是天天一样", combos.size() > 1);
    }

    @Test
    public void powerAndWeakCombineMultiplicatively() {
        DailyChallenge challenge = DailyChallenge.of("2026-12-10",
                DailyChallenge.Buff.POWER, DailyChallenge.Debuff.WEAK);

        // 火力 +20% 又被 -20% 压回去，最终 0.96；这是"同维度相乘"的设计。
        assertEquals(1.2 * 0.8, challenge.heroPowerFactor(), 1e-9);
        assertEquals(1.0, challenge.heroHpFactor(), 1e-9);
        assertEquals(1.0, challenge.enemySpeedFactor(), 1e-9);
    }

    @Test
    public void modifiersHavePlayerFacingText() {
        for (DailyChallenge.Buff buff : DailyChallenge.Buff.values()) {
            assertTrue("增益需要中文名", buff.displayName().length() > 0);
            assertTrue("增益需要说明", buff.description().length() > 0);
        }
        for (DailyChallenge.Debuff debuff : DailyChallenge.Debuff.values()) {
            assertTrue("减益需要中文名", debuff.displayName().length() > 0);
            assertTrue("减益需要说明", debuff.description().length() > 0);
        }
    }
}
