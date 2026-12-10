package edu.hitsz.aircraftwar.core.battle;

/**
 * 联机对战协议常量（与服务端 {@code BattleMessageCodec} 同源）。
 *
 * <p>只放字面量与数值，不放解析逻辑：解析在 {@code network/JsonCodec}，
 * 这样 {@code core/} 仍然零第三方依赖、可跑纯 JVM 单测。
 *
 * <p>协议口径见 {@code docs/18-S4网络对战实施计划.md} §3.3。
 */
public final class BattleProtocol {

    // ===== 客户端 -> 服务端 =====
    public static final String HELLO = "HELLO";
    /** 建房：服务端生成房间号并回 ROOM。 */
    public static final String CREATE = "CREATE";
    public static final String JOIN = "JOIN";
    public static final String STATE = "STATE";
    public static final String DEAD = "DEAD";
    public static final String LEAVE = "LEAVE";
    public static final String PING = "PING";

    // ===== 服务端 -> 客户端 =====
    public static final String WELCOME = "WELCOME";
    public static final String ROOM = "ROOM";
    public static final String START = "START";
    public static final String OPPONENT = "OPPONENT";
    public static final String PEER_DEAD = "PEER_DEAD";
    public static final String PEER_LEFT = "PEER_LEFT";
    public static final String OVER = "OVER";
    public static final String ERROR = "ERROR";
    public static final String PONG = "PONG";

    // ===== 字段名 =====
    public static final String FIELD_TYPE = "type";
    public static final String FIELD_PLAYER_ID = "playerId";
    public static final String FIELD_NAME = "name";
    public static final String FIELD_ROOM_ID = "roomId";
    public static final String FIELD_DIFFICULTY = "difficulty";
    /** S5 增强：START 下发的对局种子，双方用同一个 Random 序列。 */
    public static final String FIELD_SEED = "seed";
    public static final String FIELD_SCORE = "score";
    public static final String FIELD_HP = "hp";
    public static final String FIELD_KILLS = "kills";
    public static final String FIELD_ALIVE = "alive";
    public static final String FIELD_SURVIVED_MS = "survivedMs";
    public static final String FIELD_WINNER_ID = "winnerId";
    public static final String FIELD_PLAYERS = "players";
    public static final String FIELD_STATUS = "status";
    public static final String FIELD_CODE = "code";
    public static final String FIELD_MESSAGE = "message";
    public static final String FIELD_OFFLINE = "offline";
    public static final String FIELD_T = "t";

    /** 大厅默认端口：与服务端 8888 一致。 */
    public static final int DEFAULT_BATTLE_PORT = 8888;
    /** 云榜默认端口：与服务端 8080 一致。 */
    public static final int DEFAULT_RANKING_PORT = 8080;
    /** 分数上报频率：10 Hz。指导书只要求"实时看到"，10 Hz 足够且不会刷屏。 */
    public static final int STATE_INTERVAL_MS = 100;
    /** 心跳：等待房间/长连接时保活，5 秒一次。 */
    public static final long PING_INTERVAL_MS = 5_000L;

    private BattleProtocol() {
    }
}
