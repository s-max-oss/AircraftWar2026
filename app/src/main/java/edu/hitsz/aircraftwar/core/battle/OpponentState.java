package edu.hitsz.aircraftwar.core.battle;

/**
 * 对手状态快照：从 {@code OPPONENT} / {@code PEER_DEAD} 解析出来的只读数据。
 *
 * <p>HUD 只关心分数和"是否还活着"，其余字段留给结算与排查。
 */
public final class OpponentState {

    private final String playerId;
    private final String name;
    private final int score;
    private final int hp;
    private final int kills;
    private final boolean alive;
    private final long survivedMs;

    public OpponentState(String playerId, String name, int score, int hp, int kills,
                         boolean alive, long survivedMs) {
        this.playerId = playerId;
        this.name = name;
        this.score = score;
        this.hp = hp;
        this.kills = kills;
        this.alive = alive;
        this.survivedMs = survivedMs;
    }

    public String playerId() {
        return playerId;
    }

    public String name() {
        return name;
    }

    public int score() {
        return score;
    }

    public int hp() {
        return hp;
    }

    public int kills() {
        return kills;
    }

    public boolean alive() {
        return alive;
    }

    public long survivedMs() {
        return survivedMs;
    }
}
