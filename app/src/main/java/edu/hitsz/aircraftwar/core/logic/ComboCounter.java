package edu.hitsz.aircraftwar.core.logic;

import edu.hitsz.aircraftwar.core.config.GameConfig;

/**
 * 连击统计（S5 增强）：相邻两次击杀间隔不超过 {@link GameConfig#COMBO_WINDOW_MS} 算连击。
 *
 * <p>为什么单独一个类：连击是纯计数规则，不依赖渲染/网络，抽出来可以 JVM 单测；
 * {@link GameLogic} 只负责在击杀时喂时间戳。
 *
 * <p>计时用调用方传入的毫秒时间戳，而不是类内自己取 {@code currentTimeMillis}，
 * 这样测试可以精确控制"刚好 2 秒"这种边界。
 */
public final class ComboCounter {

    private int current;
    private int max;
    private long lastKillAt = -1L;

    /** 记录一次击杀；{@code now} 为击杀发生的毫秒时间戳。 */
    public void onKill(long now) {
        if (lastKillAt >= 0 && now - lastKillAt <= GameConfig.COMBO_WINDOW_MS) {
            current++;
        } else {
            current = 1;
        }
        lastKillAt = now;
        if (current > max) {
            max = current;
        }
    }

    public int current() {
        return current;
    }

    /** 本次击杀可用的得分倍率（随当前连击增长，封顶见 {@link GameConfig#COMBO_BONUS_MAX}）。 */
    public double multiplier() {
        return multiplierFor(current);
    }

    /**
     * 给定连击数对应的得分倍率。
     *
     * <p>静态方法让结算页可以只凭"最高连击"算展示用的加成百分比，不需要还原计数过程。
     */
    public static double multiplierFor(int combo) {
        if (combo <= 1) {
            return 1.0;
        }
        int maxSteps = (int) Math.round(GameConfig.COMBO_BONUS_MAX / GameConfig.COMBO_BONUS_STEP);
        int steps = Math.min(combo - 1, maxSteps);
        return 1.0 + steps * GameConfig.COMBO_BONUS_STEP;
    }

    /** 加成百分比（结算页展示用），例如 18 连 → 50。 */
    public static int bonusPercentFor(int combo) {
        return (int) Math.round((multiplierFor(combo) - 1.0) * 100);
    }

    /** 本局最高连击；一次击杀也算 1 连。 */
    public int max() {
        return max;
    }

    public void reset() {
        current = 0;
        max = 0;
        lastKillAt = -1L;
    }
}
