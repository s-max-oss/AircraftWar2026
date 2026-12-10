package edu.hitsz.aircraftwar.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 一行一 JSON 的编解码（与服务端 {@code JsonUtil} 对偶）。
 *
 * <p>为什么关掉 HTML 转义：昵称含中文/标点时保持可读，日志里排查方便；
 * 两端都是自家客户端，不存在拼 HTML 的场景。
 *
 * <p>数据流位置：BattleClient 发送前用 {@link #toLine} 压成一行，收到一行后用
 * {@link #parse} 还原；切帧由 Socket 层的 {@code println}/{@code readLine} 负责，
 * 所以这里不处理换行拼接。
 */
public final class JsonCodec {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private JsonCodec() {
    }

    public static Gson gson() {
        return GSON;
    }

    public static JsonObject parse(String line) {
        return JsonParser.parseString(line).getAsJsonObject();
    }

    /** 序列化成一行；Gson 会转义换行，保证一行就是一条完整消息。 */
    public static String toLine(JsonObject object) {
        return GSON.toJson(object);
    }
}
