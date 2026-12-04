package edu.hitsz.aircraftwar.network;

import com.google.gson.JsonObject;

import org.junit.Test;

import edu.hitsz.aircraftwar.core.battle.BattleProtocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * 行分帧编解码：一条消息必须是一行，不能因为昵称/消息内容里的换行把一行拆成两条。
 */
public class JsonCodecTest {

    @Test
    public void roundTripKeepsChinese() {
        JsonObject message = new JsonObject();
        message.addProperty(BattleProtocol.FIELD_TYPE, BattleProtocol.HELLO);
        message.addProperty(BattleProtocol.FIELD_NAME, "孙驰");

        String line = JsonCodec.toLine(message);
        JsonObject parsed = JsonCodec.parse(line);

        assertEquals("孙驰", parsed.get(BattleProtocol.FIELD_NAME).getAsString());
    }

    @Test
    public void newlineInsideValueIsEscaped() {
        JsonObject message = new JsonObject();
        message.addProperty("text", "第一行\n第二行");

        String line = JsonCodec.toLine(message);

        assertFalse(line.contains("\n"));
        assertEquals("第一行\n第二行", JsonCodec.parse(line).get("text").getAsString());
    }
}
