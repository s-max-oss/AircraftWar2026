package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.aircraftwar.core.aircraft.AbstractAircraft;

/**
 * 每日挑战的"同一关"证明（S5）。
 *
 * <p>做法：用同一个 {@link DailySeed} 种子分别构造两局普通难度，各跑 240 个逻辑帧，
 * 把在场敌机的类型、坐标、速度序列化成字符串列表比较。相同种子必须完全一致，
 * 不同种子必须不同——两者一起排除了"其实没用到种子"的假阳性。
 *
 * <p>注意：{@code HeroAircraft} 与 {@code PlayerLevelManager} 是单例，每次构造
 * {@link NormalGame} 都会复位，所以两局是公平起点；测试串行执行（JUnit 默认），
 * 同一时刻只有一个局在跑。
 */
public class DailyChallengeDeterminismTest {

    private static final String DAY = "2026-12-10";
    private static final int TICK_COUNT = 240;

    /** 空事件实现：确定性只关心生成/移动，不关心音效与结算。 */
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
    public void sameDayProducesSameEnemySequence() {
        List<String> first = runToSnapshot(DAY);
        List<String> second = runToSnapshot(DAY);

        assertFalse("跑完应当有在场敌机，否则比较没有意义", first.isEmpty());
        assertEquals(first, second);
    }

    @Test
    public void differentDayProducesDifferentSequence() {
        List<String> first = runToSnapshot(DAY);
        List<String> second = runToSnapshot("2026-12-11");

        assertNotEquals("不同日期的敌机序列不应相同", first, second);
    }

    /** 用指定日期的种子跑一局，返回敌机快照（类型 + 坐标 + 速度）。 */
    private static List<String> runToSnapshot(String day) {
        NormalGame game = new NormalGame("测试机长", NO_OP, DailySeed.randomFor(day));
        for (int i = 0; i < TICK_COUNT; i++) {
            game.tick();
        }
        List<String> snapshot = new ArrayList<>();
        for (AbstractAircraft enemy : game.getEnemyAircrafts()) {
            snapshot.add(enemy.getClass().getSimpleName()
                    + "@" + enemy.getLocationX() + "," + enemy.getLocationY()
                    + "|" + enemy.getSpeedX() + "," + enemy.getSpeedY()
                    + "|hp" + enemy.getHp());
        }
        return snapshot;
    }
}
