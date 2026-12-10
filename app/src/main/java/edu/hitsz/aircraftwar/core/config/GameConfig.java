package edu.hitsz.aircraftwar.core.config;

/**
 * 全局常量的唯一来源（AGENTS §7 铁律 3）。
 *
 * <p>数值全部照抄迁移源 commit 50474cc，未改动任何平衡参数：逻辑层只依赖这里的数值，
 * 不再反向 import 桌面版的 {@code Main} / {@code ImageManager}。
 *
 * <p>为什么图片尺寸也在这里：迁移源用 {@code ImageManager.*_IMAGE.getWidth()} 算敌人出生 x 坐标，
 * 把 {@code java.awt.image.BufferedImage} 带进了逻辑层。Android 侧图片由 {@code platform}
 * 注入，逻辑层只需要知道"这张图多大"，所以尺寸进常量、图片对象不进 core。
 *
 * <p>暂未收进来的：各难度档的攻防数值（基础攻击力、敌机数量上限、随难度提升的调整表）仍留在
 * 三个难度子类里，属 S2 的 Profile 化重构，见 {@code docs/03-实验二说明.md}「遗留问题」。
 *
 * @author hitsz
 */
public final class GameConfig {

    private GameConfig() {
    }

    // ==================== 画布与节拍 ====================

    /** 逻辑画布宽。手机屏宽千差万别，但宽度始终保持 512，横向手感与判定不变。 */
    public static final int WINDOW_WIDTH = 512;
    /** 桌面版设计高度，也是"视口未注入"时的默认高度（单测跑这个值）。 */
    public static final int DESIGN_HEIGHT = 768;
    /**
     * 逻辑画布高。<b>这是本类唯一的可变字段</b>。
     *
     * <p>桌面版窗口是 512×768（2:3），手机屏是 9:20 甚至更长。若强行沿用 768，画面只能
     * letterbox，上下各留一大条黑边（S2 实测：1080×2400 上黑边占 32%）。
     * 所以由平台层用 {@link #setViewportHeight(int)} 按屏幕比例注入：
     * 宽度不变、高度"长高"，等于把战场向上下延伸，飞机与判定不变形。
     *
     * <p>默认值等于 {@link #DESIGN_HEIGHT}，保证 JVM 单测（不注入视口）行为与桌面版一致。
     */
    public static int WINDOW_HEIGHT = DESIGN_HEIGHT;
    /** 逻辑帧间隔（毫秒）。桌面版 {@code Timer(40ms)}，Android 渲染线程沿用同一节拍。 */
    public static final int TICK_MS = 40;

    /**
     * 注入视口高度（逻辑单位）。只允许平台层在创建 {@code GameLogic} 之前调用一次。
     *
     * @param height 逻辑高度，必须为正；非法值忽略，保持默认 768
     */
    public static void setViewportHeight(int height) {
        if (height > 0) {
            WINDOW_HEIGHT = height;
        }
    }

    /**
     * 视口相对桌面版的纵向倍率（手机约 1.48）。
     *
     * <p>用途：把<b>纵向</b>速度同比放大，让"敌机从顶飞到屏幕底"的<b>时间</b>与桌面版一致；
     * 横向速度不缩放，因为宽度仍然是 512。
     */
    public static double verticalScale() {
        return WINDOW_HEIGHT / (double) DESIGN_HEIGHT;
    }

    /** 按视口倍率换算一个纵向速度/位移常量（四舍五入到整数像素）。 */
    public static int scaledSpeed(int baseSpeed) {
        return (int) Math.round(baseSpeed * verticalScale());
    }

    // ==================== 图片尺寸 ====================

    /**
     * 19 张资源图的原始像素尺寸，必须与 {@code res/drawable-nodpi/} 里的文件一致：
     * 碰撞判定直接把 width/height 当矩形框用，尺寸错了就会"看得见打不着"。
     */
    public enum Sprite {
        BACKGROUND(512, 768),
        HERO(100, 83),
        MOB(75, 50),
        ELITE(105, 68),
        ELITE_PLUS(105, 68),
        ELITE_PRO(100, 83),
        BOSS(300, 200),
        HERO_BULLET(10, 25),
        ENEMY_BULLET(10, 18),
        ICON(35, 27),
        PROP_HP(33, 30),
        PROP_BOMB(34, 34),
        PROP_BULLET(35, 33),
        PROP_BULLET_PLUS(34, 34),
        PROP_FREEZE(35, 35);

        public final int width;
        public final int height;

        Sprite(int width, int height) {
            this.width = width;
            this.height = height;
        }
    }

    // ==================== 射击与伤害基准 ====================

    /** 英雄机射击周期（帧），实际周期还要除以等级攻速加成。 */
    public static final double SHOOT_HERO_CYCLE = 10;
    /** 敌机射击周期（帧）。 */
    public static final double SHOOT_ENEMY_CYCLE = 50;
    /** 敌弹威力基准；各难度在 {@code baseEnemyPower} 上做加减，公式固定为 {@code power + base - 40}。 */
    public static final int BASE_ENEMY_POWER = 40;
    /** 英雄机基础火力，等级加成在此之上累加。 */
    public static final int HERO_POWER_BASE = 30;
    /**
     * 英雄机初始/重开时的血量上限。原桌面版把 100 写死在 {@code HeroAircraft} 构造器里，
     * 重开时只重置 {@code hp = maxHp}，升级加过的上限会一直带下去（S2 修复）。
     */
    public static final int HERO_BASE_HP = 100;
    /** Boss 子弹威力。 */
    public static final int BOSS_BULLET_POWER = 40;
    /** 顶级精英敌机子弹威力。 */
    public static final int ELITE_PRO_BULLET_POWER = 40;
    /**
     * 英雄机重开时距底部的距离。迁移源两处取值不一致（首次创建贴图底边、重开固定 100），
     * 这里原样保留，避免"修"出行为差异。
     */
    public static final int HERO_RESET_BOTTOM_MARGIN = 100;

    // ==================== 生成周期（帧） ====================

    /** 基类默认周期，难度子类未覆盖时使用。 */
    public static final double DEFAULT_ENEMY_SPAWN_CYCLE = 20;
    public static final double DEFAULT_ELITE_SPAWN_CYCLE = 60;
    public static final double DEFAULT_ELITE_PLUS_SPAWN_CYCLE = 100;
    public static final double DEFAULT_ELITE_PRO_SPAWN_CYCLE = 150;
    public static final double DEFAULT_BOSS_SPAWN_CYCLE = 300;

    public static final double SIMPLE_ENEMY_SPAWN_CYCLE = 20;
    public static final double SIMPLE_ELITE_SPAWN_CYCLE = 60;
    public static final double SIMPLE_ELITE_PLUS_SPAWN_CYCLE = 100;

    public static final double NORMAL_ENEMY_SPAWN_CYCLE = 16;
    public static final double NORMAL_ELITE_SPAWN_CYCLE = 45;
    public static final double NORMAL_ELITE_PLUS_SPAWN_CYCLE = 80;

    public static final double HARD_ENEMY_SPAWN_CYCLE = 12;
    public static final double HARD_ELITE_SPAWN_CYCLE = 35;
    public static final double HARD_ELITE_PLUS_SPAWN_CYCLE = 60;
    public static final double HARD_ELITE_PRO_SPAWN_CYCLE = 100;

    // ==================== 同屏数量上限（基类默认） ====================

    public static final int BASE_ENEMY_MAX = 10;
    public static final int BASE_ELITE_MAX = 5;
    public static final int BASE_ELITE_PLUS_MAX = 2;
    public static final int BASE_ELITE_PRO_MAX = 1;
    public static final int BASE_BOSS_MAX = 1;

    // ==================== 分数表（经验与分数同值） ====================

    public static final int SCORE_MOB = 10;
    public static final int SCORE_ELITE = 30;
    public static final int SCORE_ELITE_PLUS = 50;
    public static final int SCORE_ELITE_PRO = 100;
    public static final int SCORE_BOSS = 500;

    // ==================== Boss 触发 ====================

    /** 基类默认的 Boss 召唤分数门槛。 */
    public static final int BOSS_SCORE_THRESHOLD = 1000;
    /** 普通难度的首次门槛与每次召唤后的增量。 */
    public static final int BOSS_SCORE_STEP_NORMAL = 500;
    /** 困难难度的首次门槛与每次召唤后的增量。 */
    public static final int BOSS_SCORE_THRESHOLD_HARD = 600;
    public static final int BOSS_SCORE_STEP_HARD = 400;
    /** "Boss 即将到来"提示的提前量（分数差）。 */
    public static final int BOSS_WARNING_LEAD = 200;
    /** 普通难度 Boss 固定血量。 */
    public static final int BOSS_HP_NORMAL = 300;
    /** 困难难度 Boss 血量 = 基准 + 召唤次数 × 增量。 */
    public static final int BOSS_HP_HARD_BASE = 400;
    public static final int BOSS_HP_HARD_STEP = 100;

    // ==================== 道具 ====================

    /** 冰冻道具持续时间（帧）。 */
    public static final int FREEZE_DURATION = 60;

    /**
     * S5 增强：连击窗口（毫秒）。相邻两次击杀间隔不超过它才算连击。
     *
     * <p>2 秒是"连续击落"的宽松口径：普通难度下击杀间隔常在这附近，
     * 既不会让连击随手可得，也不至于一次连击都凑不出来。
     */
    public static final long COMBO_WINDOW_MS = 2000L;

    /**
     * S5 增强：连击加分——连击数每多 1，本次击杀得分 +5%。
     *
     * <p>第 1 杀是 1.0 倍，第 2 杀 1.05，第 3 杀 1.10……与 {@link #COMBO_BONUS_MAX} 配合封顶。
     * 只放大分数，不放大经验（与每日挑战"战功加成"的取舍一致）。
     */
    public static final double COMBO_BONUS_STEP = 0.05;

    /** 连击加分上限（+50%，即 1.5 倍）。 */
    public static final double COMBO_BONUS_MAX = 0.5;

    // ==================== 等级成长（PlayerLevelManager） ====================

    /** 第 i 级升到 i+1 所需的累计经验；下标即等级。只读，不要原地修改。 */
    public static final int[] EXP_THRESHOLDS = {0, 200, 500, 1000, 1800, 3000, 5000, 8000, 12000, 18000};
    /** 升级时增加的血量上限，下标为 {@code level - 1}。 */
    public static final int[] LEVEL_HP_BONUS = {100, 20, 20, 20, 30, 30, 30, 40, 40, 50};
    /** 升级时增加的火力，下标为 {@code level - 1}。 */
    public static final int[] LEVEL_POWER_BONUS = {30, 5, 5, 5, 10, 10, 10, 15, 15, 20};
    /** 每提升该倍数级数，攻速加成加一档。 */
    public static final double SHOOT_SPEED_INTERVAL = 5;
    /** 每档攻速加成比例。 */
    public static final double SHOOT_SPEED_BONUS = 0.1;
    /** 攻速加成上限。 */
    public static final double SHOOT_SPEED_BONUS_MAX = 0.5;
}
