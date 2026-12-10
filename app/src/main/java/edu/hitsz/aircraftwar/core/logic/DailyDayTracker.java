package edu.hitsz.aircraftwar.core.logic;

/**
 * 每日挑战页的"当前日键"跟踪器（S5 迭代 3：跨 0 点自动换题）。
 *
 * <p>页面在打开时固定 dayKey；如果玩家停在页面过夜（或切后台很久再回来），
 * 第二天 00:00 之后应换成新的一天。把比较逻辑抽成纯 Java 小类，
 * 才能不依赖 Android 时间/界面单测；页面只负责在 {@code onResume} 调 {@link #refresh(String)}。
 */
public final class DailyDayTracker {

    private String currentDay;

    public DailyDayTracker(String initialDay) {
        this.currentDay = initialDay == null ? "" : initialDay;
    }

    public String currentDay() {
        return currentDay;
    }

    /**
     * 用"今天"的日键检查是否跨天。
     *
     * @param today {@link DailySeed#todayKey()} 的结果；空值忽略
     * @return true 表示日键已变化（调用方需要刷新题面/日榜）
     */
    public boolean refresh(String today) {
        if (today == null || today.isEmpty() || today.equals(currentDay)) {
            return false;
        }
        currentDay = today;
        return true;
    }
}
