package edu.hitsz.aircraftwar.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.aircraftwar.core.battle.BattleProtocol;
import edu.hitsz.aircraftwar.core.battle.BattleResult;
import edu.hitsz.aircraftwar.core.battle.OpponentState;

/**
 * 把服务端 JSON 解析成 {@code core/battle} 的纯数据对象。
 *
 * <p>单独抽出来是为了能 JVM 单测：解析规则（缺字段、null、类型错误怎么兜底）
 * 是协议的一部分，不该埋在一个连 Socket 的类里。
 */
public final class BattleMessageParser {

    private BattleMessageParser() {
    }

    /**
     * START 里的对局种子（S5 增强）。
     *
     * <p>旧服务端不带该字段时返回 0，调用方据此回退"各自随机"，保证协议向后兼容。
     */
    public static long startSeed(JsonObject message) {
        return longValue(message, BattleProtocol.FIELD_SEED);
    }

    public static OpponentState opponent(JsonObject message) {        return new OpponentState(
                string(message, BattleProtocol.FIELD_PLAYER_ID),
                string(message, BattleProtocol.FIELD_NAME),
                integer(message, BattleProtocol.FIELD_SCORE),
                integer(message, BattleProtocol.FIELD_HP),
                integer(message, BattleProtocol.FIELD_KILLS),
                bool(message, BattleProtocol.FIELD_ALIVE, true),
                longValue(message, BattleProtocol.FIELD_SURVIVED_MS));
    }

    public static BattleResult over(JsonObject message) {
        String winnerId = message.has(BattleProtocol.FIELD_WINNER_ID)
                && !message.get(BattleProtocol.FIELD_WINNER_ID).isJsonNull()
                ? message.get(BattleProtocol.FIELD_WINNER_ID).getAsString() : null;

        List<BattleResult.BattlePlayer> players = new ArrayList<>();
        JsonElement element = message.get(BattleProtocol.FIELD_PLAYERS);
        if (element != null && element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement item : array) {
                if (!item.isJsonObject()) {
                    continue;
                }
                JsonObject player = item.getAsJsonObject();
                players.add(new BattleResult.BattlePlayer(
                        string(player, BattleProtocol.FIELD_PLAYER_ID),
                        string(player, BattleProtocol.FIELD_NAME),
                        integer(player, BattleProtocol.FIELD_SCORE),
                        integer(player, BattleProtocol.FIELD_KILLS),
                        bool(player, BattleProtocol.FIELD_ALIVE, false),
                        longValue(player, BattleProtocol.FIELD_SURVIVED_MS),
                        bool(player, BattleProtocol.FIELD_OFFLINE, false)));
            }
        }
        return new BattleResult(winnerId, players);
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString() : "";
    }

    private static int integer(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsInt() : 0;
    }

    private static long longValue(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsLong() : 0L;
    }

    private static boolean bool(JsonObject object, String key, boolean fallback) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsBoolean() : fallback;
    }
}
