package edu.hitsz.aircraftwar.core.logic;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Random;

/**
 * 每日挑战的确定性种子（S5 / 实验六）。
 *
 * <p>口径：同一天<b>所有玩家</b>用同一个 {@link Random} 序列，所以敌人的出生位置、速度、
 * 掉落判定完全一致；日榜按 {@code yyyy-MM-dd} 切分（时区固定 {@link #ZONE}，不随手机设置变）。
 *
 * <p>为什么不用 {@code String.hashCode()}：它虽然规范固定，但只有 32 位，且没有"版本盐"——
 * 以后想换生成规则就没法区分新旧种子。这里用 FNV-1a 64 位 + 固定盐
 * {@link #SEED_SALT}，服务端 {@code DailySeedUtil} 用同一算法独立实现，两端各写一个
 * 固定向量单测，等价于"协议级"一致性证明。
 *
 * <p>为什么跨设备也能一致：{@link Random} 的算法由 JDK 规范固定（48 位线性同余），
 * 同一 seed 在任何 Android 设备与 PC 上产生的 {@code nextDouble()} 序列相同。
 *
 * <p>纯 Java，无 {@code android.*} / {@code java.awt.*} 依赖，可直接跑 JVM 单测。
 */
public final class DailySeed {

    /** 日切分时区：与课程/联调使用的北京时间一致，避免手机时区不同出现"今天"不一致。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 种子版本盐。改生成规则时必须改它，让新旧种子不撞车（相当于给种子算法留了版本位）。
     */
    public static final String SEED_SALT = "AircraftWar2026-daily:v1:";

    /**
     * 每日挑战固定难度：普通（2）。
     *
     * <p>为什么不跟随主菜单所选难度：日榜是"全服同一关"的排名，难度不同没有可比性。
     */
    public static final int CHALLENGE_DIFFICULTY = 2;

    private DailySeed() {
    }

    /**
     * 把时间戳换算成日榜键（{@code yyyy-MM-dd}，北京时间）。
     *
     * <p>注意只用 Java 8 基线 API（{@code Instant.atZone} + {@code LocalDate.toString}）：
     * {@code LocalDate.ofInstant} 是 Java 9 才有的方法，真机（Android 10/11）运行时没有，
     * 会抛 {@code NoSuchMethodError}——S5 实测踩过（见 {@code docs/07} 踩坑记录）。
     *
     * @param epochMillis UTC 毫秒时间戳
     * @return 例如 {@code 2026-12-10}
     */
    public static String dayKey(long epochMillis) {
        return Instant.ofEpochMilli(epochMillis).atZone(ZONE).toLocalDate().toString();
    }

    /** 当天日榜键（北京时间）。 */
    public static String todayKey() {
        return dayKey(System.currentTimeMillis());
    }

    /**
     * 由日榜键算 64 位种子。同一天必同值，不同天极大概率不同（单测覆盖固定向量）。
     *
     * @param dayKey {@code yyyy-MM-dd}
     * @return FNV-1a 64 位哈希
     */
    public static long seedFor(String dayKey) {
        return fnv1a64(SEED_SALT + dayKey);
    }

    /** 每日挑战用的随机源：同一 {@code dayKey} 得到同一序列。 */
    public static Random randomFor(String dayKey) {
        return new Random(seedFor(dayKey));
    }

    /** 16 进制展示（页面与验收 curl 对照用）。 */
    public static String hex(long seed) {
        return Long.toHexString(seed);
    }

    /**
     * FNV-1a 64 位哈希（规格固定，服务端必须逐字节一致）。
     *
     * <p>字节序固定为 UTF-8；只用到位运算与乘法，不依赖平台默认编码。
     */
    static long fnv1a64(String text) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xffL);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
