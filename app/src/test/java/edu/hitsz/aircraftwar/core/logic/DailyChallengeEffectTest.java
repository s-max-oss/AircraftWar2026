package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Random;

import edu.hitsz.aircraftwar.core.aircraft.MobEnemy;
import edu.hitsz.aircraftwar.core.config.GameConfig;

/**
 * 每日修正的数值落地测试（S5 迭代 2）。
 *
 * <p>放在 {@code core.logic} 包才能访问 {@code protected} 的 {@code shootHeroCycle}、
 * {@code enemySpawnCycle}、{@code applyScore}、{@code tuneSpawnedEnemy}。
 * 用"指定组合"的 {@link DailyChallenge#of(String, DailyChallenge.Buff, DailyChallenge.Debuff)}
 * 逐项验证，避免依赖某一天恰好抽到什么。
 */
public class DailyChallengeEffectTest {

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
    public void armorRaisesHeroHp() {
        NormalGame game = with(DailyChallenge.Buff.ARMOR, DailyChallenge.Debuff.TOUGH);
        // 100 × 1.25 = 125
        assertEquals(125, game.getHeroAircraft().getMaxHp());
        assertEquals(125, game.getHeroAircraft().getHp());
    }

    @Test
    public void rapidShortensHeroShootCycle() {
        NormalGame game = with(DailyChallenge.Buff.RAPID, DailyChallenge.Debuff.FAST);
        // 基准 10 帧 × 0.85 = 8.5
        assertEquals(8.5, game.shootHeroCycle, 1e-9);
    }

    @Test
    public void swarmShortensEnemySpawnCycle() {
        NormalGame game = with(DailyChallenge.Buff.POWER, DailyChallenge.Debuff.SWARM);
        // 普通难度基准 16 帧 × 0.8 = 12.8
        assertEquals(12.8, game.enemySpawnCycle, 1e-9);
    }

    @Test
    public void toughScalesSpawnedEnemyHp() {
        NormalGame game = with(DailyChallenge.Buff.POWER, DailyChallenge.Debuff.TOUGH);
        MobEnemy enemy = new MobEnemy(100, 0, 0, 3, 30);
        game.tuneSpawnedEnemy(enemy);
        // 30 × 1.25 = 37.5 → 四舍五入 38，并补满
        assertEquals(38, enemy.getMaxHp());
        assertEquals(38, enemy.getHp());
    }

    @Test
    public void fastScalesSpawnedEnemySpeed() {
        NormalGame game = with(DailyChallenge.Buff.POWER, DailyChallenge.Debuff.FAST);
        MobEnemy enemy = new MobEnemy(100, 0, 0, 10, 30);
        game.tuneSpawnedEnemy(enemy);
        // 10 × 1.15 = 11.5 → 12
        assertEquals(12, enemy.getSpeedY());
        assertEquals(0, enemy.getSpeedX());
    }

    @Test
    public void scoreFactorAppliesOnlyInChallenge() {
        NormalGame challengeGame = with(DailyChallenge.Buff.SCORE, DailyChallenge.Debuff.FAST);
        assertEquals(12, challengeGame.applyScore(GameConfig.SCORE_MOB));

        NormalGame normalGame = new NormalGame("普通", NO_OP, new Random(1));
        assertEquals(10, normalGame.applyScore(GameConfig.SCORE_MOB));
        // 普通局英雄机不被修正
        assertEquals(GameConfig.HERO_BASE_HP, normalGame.getHeroAircraft().getMaxHp());
    }

    private static NormalGame with(DailyChallenge.Buff buff, DailyChallenge.Debuff debuff) {
        DailyChallenge challenge = DailyChallenge.of("2026-12-10", buff, debuff);
        return new NormalGame("测试", NO_OP, new Random(1), challenge);
    }
}
