package edu.hitsz.aircraftwar.core.aircraft.factory;

import edu.hitsz.aircraftwar.core.aircraft.AbstractAircraft;

import java.util.Random;

/**
 * 敌机工厂接口。
 *
 * <p>迁移说明：来自 {@code edu.hitsz.aircraft.factory.EnemyAircraftFactory}（commit 50474cc）。
 * S5 起 {@code createAircraft} 多收一个 {@link Random}：每日挑战要把"出生位置/速度"的随机
 * 序列固定下来，工厂不能再直接调 {@code Math.random()}。
 */
public interface EnemyAircraftFactory {

    /**
     * @param random 本局随机源（普通局随机、每日挑战固定种子）
     */
    AbstractAircraft createAircraft(int locationX, int locationY, int difficultyLevel, Random random);
}
