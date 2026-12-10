package edu.hitsz.aircraftwar.core.record;

/**
 * 一局游戏的成绩记录。
 *
 * <p>迁移说明：来自 {@code edu.hitsz.dao.GameRecord}（commit 50474cc），8 个字段与序列化能力保留。
 * S3 起持久化改为 SQLite（{@code platform/storage/SqliteRecordDao}），本类仍是纯数据对象；
 * 难度中文名统一由 UI 的 {@code DifficultyLabels} 映射，这里不再保留两套不一致的 switch。
 *
 * @author hitsz
 */
public class GameRecord implements java.io.Serializable {

    private int id;
    private String name;
    private int score;
    private int enemiesKilled;
    private long gameTime;
    private long recordTime;
    /** 终局等级 1–5（随游戏时间提升）。 */
    private int difficulty;
    /** 开局档位 1/2/3（主菜单选择），排行榜按它筛选。 */
    private int initialDifficulty;
    /**
     * S5：每日挑战的日榜键（{@code yyyy-MM-dd}，北京时间）；普通局为 {@code null}。
     *
     * <p>为什么落库而不是只放内存：日榜页要显示"我的今日最佳"，并要求换设备/重启后仍在；
     * 服务端日榜是"全服"的，本地这份是"我"的。
     */
    private String dailyDay;
    /**
     * S5：日榜同步标记。0 = 本地已存、尚未上传日榜；1 = 已上传。
     *
     * <p>普通局恒为 0，不参与同步（同步查询只挑 {@code dailyDay} 非空且 synced=0 的记录）。
     */
    private int synced;

    public GameRecord() {
    }

    public GameRecord(int id, String name, int score, int enemiesKilled, long gameTime,
                      long recordTime, int difficulty, int initialDifficulty) {
        this(id, name, score, enemiesKilled, gameTime, recordTime, difficulty,
                initialDifficulty, null);
    }

    public GameRecord(int id, String name, int score, int enemiesKilled, long gameTime,
                      long recordTime, int difficulty, int initialDifficulty, String dailyDay) {
        this.id = id;
        this.name = name;
        this.score = score;
        this.enemiesKilled = enemiesKilled;
        this.gameTime = gameTime;
        this.recordTime = recordTime;
        this.difficulty = difficulty;
        this.initialDifficulty = initialDifficulty;
        this.dailyDay = dailyDay;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public int getEnemiesKilled() {
        return enemiesKilled;
    }

    public void setEnemiesKilled(int enemiesKilled) {
        this.enemiesKilled = enemiesKilled;
    }

    public long getGameTime() {
        return gameTime;
    }

    public void setGameTime(long gameTime) {
        this.gameTime = gameTime;
    }

    public long getRecordTime() {
        return recordTime;
    }

    public void setRecordTime(long recordTime) {
        this.recordTime = recordTime;
    }

    public int getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(int difficulty) {
        this.difficulty = difficulty;
    }

    public int getInitialDifficulty() {
        return initialDifficulty;
    }

    public void setInitialDifficulty(int initialDifficulty) {
        this.initialDifficulty = initialDifficulty;
    }

    /** 每日挑战日榜键；普通局返回 {@code null}。 */
    public String getDailyDay() {
        return dailyDay;
    }

    public void setDailyDay(String dailyDay) {
        this.dailyDay = dailyDay;
    }

    /** 是否每日挑战记录（日榜页与记录页用它区分）。 */
    public boolean isDailyChallenge() {
        return dailyDay != null && !dailyDay.isEmpty();
    }

    public int getSynced() {
        return synced;
    }

    public void setSynced(int synced) {
        this.synced = synced;
    }

    @Override
    public String toString() {
        return "GameRecord{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", score=" + score +
                ", enemiesKilled=" + enemiesKilled +
                ", gameTime=" + gameTime +
                ", recordTime=" + recordTime +
                ", difficulty=" + difficulty +
                ", initialDifficulty=" + initialDifficulty +
                ", dailyDay='" + dailyDay + '\'' +
                ", synced=" + synced +
                '}';
    }
}
