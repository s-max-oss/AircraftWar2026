package edu.hitsz.aircraftwar.core.logic;

import java.util.Random;

/**
 * 每日挑战的"今日修正"：每天从固定池里抽 1 条增益 + 1 条减益（S5 迭代）。
 *
 * <p>为什么加修正：只固定种子只能保证"同一关"，但玩家感受不到"今天有什么不一样"；
 * 每天多一组明示的 buff/debuff，才能让挑战有当天的记忆点，同时不破坏可比性——
 * 修正由日键确定性派生，所有人同一天拿到同一组。
 *
 * <p>修正只作用于每日挑战（固定普通难度），普通局不注入，因此不影响 S1–S4 的玩法。
 * 所有数值都是倍率，最终由 {@code GameLogic} 在英雄机、敌机、生成周期与计分处各应用一次。
 *
 * <p>纯 Java，可用 JVM 单测直接验证"同一天组合一致、不同天组合不同、数值生效"。
 */
public final class DailyChallenge {

    private final String day;
    private final Buff buff;
    private final Debuff debuff;

    private DailyChallenge(String day, Buff buff, Debuff debuff) {
        this.day = day;
        this.buff = buff;
        this.debuff = debuff;
    }

    /** 按日键确定性抽取当日修正。 */
    public static DailyChallenge of(String day) {
        // 用独立的派生种子，避免"抽修正"消耗掉 GameLogic 那串随机数。
        Random random = new Random(DailySeed.seedFor(day + "#mods"));
        Buff buff = Buff.values()[random.nextInt(Buff.values().length)];
        Debuff debuff = Debuff.values()[random.nextInt(Debuff.values().length)];
        return new DailyChallenge(day, buff, debuff);
    }

    /** 测试/调试用：指定组合，验证效果数值。 */
    public static DailyChallenge of(String day, Buff buff, Debuff debuff) {
        return new DailyChallenge(day, buff, debuff);
    }

    public String day() {
        return day;
    }

    public Buff buff() {
        return buff;
    }

    public Debuff debuff() {
        return debuff;
    }

    // ==================== 合并后的倍率（buff 与 debuff 同维度相乘） ====================

    /** 英雄机火力倍率（火力增幅 × 火力压制）。 */
    public double heroPowerFactor() {
        return buff.heroPowerFactor * debuff.heroPowerFactor;
    }

    /** 英雄机生命上限倍率。 */
    public double heroHpFactor() {
        return buff.heroHpFactor;
    }

    /** 英雄机射击周期倍率（小于 1 = 更快）。 */
    public double heroShootCycleFactor() {
        return buff.heroShootCycleFactor;
    }

    /** 击杀得分倍率。 */
    public double scoreFactor() {
        return buff.scoreFactor;
    }

    /** 敌机速度倍率。 */
    public double enemySpeedFactor() {
        return debuff.enemySpeedFactor;
    }

    /** 敌机生成周期倍率（小于 1 = 更密集）。 */
    public double enemySpawnCycleFactor() {
        return debuff.enemySpawnCycleFactor;
    }

    /** 敌机血量倍率。 */
    public double enemyHpFactor() {
        return debuff.enemyHpFactor;
    }

    /** 一句话描述，游戏页横幅用（不显示具体种子）。 */
    public String bannerText() {
        return buff.displayName + " + " + debuff.displayName;
    }

    // ==================== 修正池 ====================

    /** 今日增益。字段依次为：英雄机火力 / 生命上限 / 射击周期 / 得分。 */
    public enum Buff {
        POWER("power", "火力增幅", "英雄机火力 +20%", 1.20, 1.00, 1.00, 1.00),
        ARMOR("armor", "装甲强化", "英雄机生命上限 +25%", 1.00, 1.25, 1.00, 1.00),
        RAPID("rapid", "极速装填", "英雄机射速 +15%", 1.00, 1.00, 0.85, 1.00),
        SCORE("score", "战功加成", "击杀得分 +20%", 1.00, 1.00, 1.00, 1.20);

        final String id;
        final String displayName;
        final String description;
        final double heroPowerFactor;
        final double heroHpFactor;
        final double heroShootCycleFactor;
        final double scoreFactor;

        Buff(String id, String displayName, String description,
             double heroPowerFactor, double heroHpFactor,
             double heroShootCycleFactor, double scoreFactor) {
            this.id = id;
            this.displayName = displayName;
            this.description = description;
            this.heroPowerFactor = heroPowerFactor;
            this.heroHpFactor = heroHpFactor;
            this.heroShootCycleFactor = heroShootCycleFactor;
            this.scoreFactor = scoreFactor;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public String description() {
            return description;
        }
    }

    /** 今日减益。字段依次为：敌机速度 / 生成周期 / 敌机血量 / 英雄机火力。 */
    public enum Debuff {
        FAST("fast", "敌军加速", "敌机速度 +15%", 1.15, 1.00, 1.00, 1.00),
        SWARM("swarm", "增援不断", "敌机生成间隔 -20%", 1.00, 0.80, 1.00, 1.00),
        TOUGH("tough", "精英装甲", "敌机血量 +25%", 1.00, 1.00, 1.25, 1.00),
        WEAK("weak", "火力压制", "英雄机火力 -20%", 1.00, 1.00, 1.00, 0.80);

        final String id;
        final String displayName;
        final String description;
        final double enemySpeedFactor;
        final double enemySpawnCycleFactor;
        final double enemyHpFactor;
        final double heroPowerFactor;

        Debuff(String id, String displayName, String description,
               double enemySpeedFactor, double enemySpawnCycleFactor,
               double enemyHpFactor, double heroPowerFactor) {
            this.id = id;
            this.displayName = displayName;
            this.description = description;
            this.enemySpeedFactor = enemySpeedFactor;
            this.enemySpawnCycleFactor = enemySpawnCycleFactor;
            this.enemyHpFactor = enemyHpFactor;
            this.heroPowerFactor = heroPowerFactor;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public String description() {
            return description;
        }
    }
}
