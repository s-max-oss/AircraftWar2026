package edu.hitsz.aircraftwar.network;

import com.google.gson.JsonObject;

import org.junit.Test;

import edu.hitsz.aircraftwar.core.battle.BattleProtocol;
import edu.hitsz.aircraftwar.core.battle.BattleResult;
import edu.hitsz.aircraftwar.core.battle.OpponentState;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 协议解析单测：缺字段、null、正常报文三种情况。
 */
public class BattleMessageParserTest {

    @Test
    public void parseStartSeed() {
        JsonObject message = JsonCodec.parse(
                "{\"type\":\"START\",\"difficulty\":3,\"seed\":5498518752669403642}");
        assertEquals(5498518752669403642L, BattleMessageParser.startSeed(message));

        // 旧服务端不带 seed：回退 0，客户端自行随机。
        assertEquals(0L, BattleMessageParser.startSeed(new JsonObject()));
    }

    @Test
    public void parseOpponent() {
        JsonObject message = new JsonObject();
        message.addProperty(BattleProtocol.FIELD_PLAYER_ID, "p2");
        message.addProperty(BattleProtocol.FIELD_SCORE, 350);
        message.addProperty(BattleProtocol.FIELD_HP, 80);
        message.addProperty(BattleProtocol.FIELD_KILLS, 3);
        message.addProperty(BattleProtocol.FIELD_ALIVE, true);

        OpponentState state = BattleMessageParser.opponent(message);

        assertEquals("p2", state.playerId());
        assertEquals(350, state.score());
        assertEquals(80, state.hp());
        assertEquals(3, state.kills());
        assertTrue(state.alive());
    }

    @Test
    public void parseOverWithWinner() {
        JsonObject message = JsonCodec.parse("{\"type\":\"OVER\",\"winnerId\":\"p1\",\"players\":["
                + "{\"playerId\":\"p1\",\"name\":\"孙驰\",\"score\":300,\"kills\":3,"
                + "\"alive\":false,\"survivedMs\":30000,\"offline\":false},"
                + "{\"playerId\":\"p2\",\"name\":\"对手\",\"score\":150,\"kills\":1,"
                + "\"alive\":false,\"survivedMs\":20000,\"offline\":false}]}");

        BattleResult result = BattleMessageParser.over(message);

        assertEquals("p1", result.winnerId());
        assertEquals(2, result.players().size());
        assertEquals("孙驰", result.find("p1").name());
        assertEquals(300, result.find("p1").score());
        assertTrue(result.isWinner("p1"));
        assertTrue(!result.isWinner("p2"));
    }

    @Test
    public void parseOverDrawHasNullWinner() {
        JsonObject message = JsonCodec.parse("{\"type\":\"OVER\",\"winnerId\":null,\"players\":[]}");

        BattleResult result = BattleMessageParser.over(message);

        assertNull(result.winnerId());
        assertTrue(result.isDraw());
    }

    @Test
    public void missingFieldsFallBackToDefaults() {
        JsonObject message = new JsonObject();

        OpponentState state = BattleMessageParser.opponent(message);

        assertEquals("", state.playerId());
        assertEquals(0, state.score());
        assertTrue(state.alive());
        assertEquals(0L, state.survivedMs());
    }
}
