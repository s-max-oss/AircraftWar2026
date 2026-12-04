package edu.hitsz.aircraftwar.core.battle;

import java.util.Collections;
import java.util.List;

/**
 * 一局对战的结果（从服务端 {@code OVER} 消息解析）。
 *
 * <p>纯数据 + 纯判断，UI 只拿它拼结算页文案；不涉及 Android，可 JVM 单测。
 */
public final class BattleResult {

    private final String winnerId;
    private final List<BattlePlayer> players;

    public BattleResult(String winnerId, List<BattlePlayer> players) {
        this.winnerId = winnerId;
        this.players = Collections.unmodifiableList(players);
    }

    public String winnerId() {
        return winnerId;
    }

    public List<BattlePlayer> players() {
        return players;
    }

    public BattlePlayer find(String playerId) {
        for (BattlePlayer player : players) {
            if (player.playerId().equals(playerId)) {
                return player;
            }
        }
        return null;
    }

    public boolean isDraw() {
        return winnerId == null;
    }

    public boolean isWinner(String playerId) {
        return winnerId != null && winnerId.equals(playerId);
    }

    /** 结算页用的单个玩家数据。 */
    public static final class BattlePlayer {
        private final String playerId;
        private final String name;
        private final int score;
        private final int kills;
        private final boolean alive;
        private final long survivedMs;
        private final boolean offline;

        public BattlePlayer(String playerId, String name, int score, int kills,
                            boolean alive, long survivedMs, boolean offline) {
            this.playerId = playerId;
            this.name = name;
            this.score = score;
            this.kills = kills;
            this.alive = alive;
            this.survivedMs = survivedMs;
            this.offline = offline;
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

        public int kills() {
            return kills;
        }

        public boolean alive() {
            return alive;
        }

        public long survivedMs() {
            return survivedMs;
        }

        public boolean offline() {
            return offline;
        }
    }
}
