package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Random;

import edu.hitsz.aircraftwar.core.config.GameConfig;

/**
 * 连击加分与 {@link GameLogic#applyScore(int)} 的联动测试。
 *
 * <p>放在 {@code core.logic} 包才能访问 {@code protected} 的 {@code comboCounter} 与
 * {@code applyScore}。验证：无连击原值、2 连 +5%、封顶 +50%，以及每日挑战倍率叠加。
 */
public class ComboScoreTest {

    private static final GameEvents NO_OP = new GameEvents() {
        @Override
        public void onBgmStart() {
        }

        @Override
        public void onHit() {
        }

        @Override
        public void onPowerUp() {
        }

        @Override
        public void onBomb() {
        }

        @Override
        public void onLevelUp(int level, int hpBonus, int powerBonus) {
        }

        @Override
        public void onBossBgmStart() {
        }

        @Override
        public void onBossBgmStop() {
        }

        @Override
        public void onGameOver() {
        }
    };

    @Test
    public void scoreGrowsWithComboAndCaps() {
        NormalGame game = new NormalGame("测试", NO_OP, new Random(1));
        assertEquals(10, game.applyScore(GameConfig.SCORE_MOB)); // 0 连

        game.comboCounter.onKill(1_000L); // 1 连 = 1.0 倍
        assertEquals(10, game.applyScore(GameConfig.SCORE_MOB));

        game.comboCounter.onKill(1_500L); // 2 连 = 1.05 倍 → 10.5 → 11
        assertEquals(11, game.applyScore(GameConfig.SCORE_MOB));

        for (int i = 0; i < 20; i++) {
            game.comboCounter.onKill(2_000L + i * 100L);
        }
        // 20+ 连已封顶 1.5 倍。
        assertEquals(15, game.applyScore(GameConfig.SCORE_MOB));
    }

    @Test
    public void dailyChallengeFactorStacksWithCombo() {
        DailyChallenge challenge = DailyChallenge.of("2026-12-10",
                DailyChallenge.Buff.SCORE, DailyChallenge.Debuff.FAST);
        NormalGame game = new NormalGame("测试", NO_OP, new Random(1), challenge);
        // 战功加成 1.2 × 连击 1.0 = 12
        assertEquals(12, game.applyScore(GameConfig.SCORE_MOB));

        game.comboCounter.onKill(1_000L);
        game.comboCounter.onKill(1_200L); // 连击 1.05 × 战功 1.2 = 1.26 → 12.6 → 13
        assertEquals(13, game.applyScore(GameConfig.SCORE_MOB));
    }
}
