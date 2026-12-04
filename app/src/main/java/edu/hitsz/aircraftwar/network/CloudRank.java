package edu.hitsz.aircraftwar.network;

/**
 * 云榜的一条记录（客户端 DTO，对应服务端 {@code RankEntry}）。
 *
 * <p>字段名必须与服务端 JSON 完全一致，Gson 按名映射；改协议要两端一起改。
 */
public final class CloudRank {

    private String name;
    private int score;
    private int difficulty;
    private long recordTime;

    public CloudRank() {
    }

    public String name() {
        return name;
    }

    public int score() {
        return score;
    }

    public int difficulty() {
        return difficulty;
    }

    public long recordTime() {
        return recordTime;
    }
}
