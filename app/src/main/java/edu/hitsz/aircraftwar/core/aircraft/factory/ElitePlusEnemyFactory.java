package edu.hitsz.aircraftwar.core.aircraft.factory;

import edu.hitsz.aircraftwar.core.aircraft.AbstractAircraft;
import edu.hitsz.aircraftwar.core.config.GameConfig;
import edu.hitsz.aircraftwar.core.aircraft.ElitePlusEnemy;

import java.util.Random;

/** 迁移说明：来自 {@code edu.hitsz.aircraft.factory.ElitePlusEnemyFactory}（commit 50474cc）。 */
public class ElitePlusEnemyFactory implements EnemyAircraftFactory {

    @Override
    public AbstractAircraft createAircraft(int locationX, int locationY, int difficultyLevel,
                                           Random random) {
        // 横向速度 0-3，纵向速度 4-6
        int speedX = (int) (random.nextDouble() * 4);
        int speedY = GameConfig.scaledSpeed(4 + (int) (random.nextDouble() * 3));
        int hp = 100;
        return new ElitePlusEnemy(locationX, locationY, speedX, speedY, hp);
    }
}
