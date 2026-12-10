package edu.hitsz.aircraftwar.core.battle;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 状态机单测：覆盖"自己死了等对手"这条最容易写错的路径。
 */
public class BattleStateMachineTest {

    @Test
    public void normalFlowConnectingToOver() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = new BattleStateMachine(recorder);

        machine.onConnecting();
        machine.onConnected();
        machine.onStart(2, 42L);
        machine.onBattleOver(result("p1", "p2"));

        assertEquals(BattlePhase.OVER, machine.phase());
        assertEquals(42L, recorder.startSeed);
        assertEquals(Arrays.asList(
                BattlePhase.CONNECTING, BattlePhase.WAITING,
                BattlePhase.RUNNING, BattlePhase.OVER), recorder.phases);
        assertEquals(1, recorder.overs);
    }

    @Test
    public void selfDeadBeforeOpponentEntersDeadWait() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);

        machine.onSelfDead();

        assertEquals(BattlePhase.ME_DEAD, machine.phase());
        assertTrue(machine.isSelfDead());
        assertFalse(machine.isOpponentDead());

        // 对手随后也死：服务端广播 OVER，状态机进 OVER。
        machine.onPeerDead(opponent(300, false));
        machine.onBattleOver(result("p2", "p1"));
        assertEquals(BattlePhase.OVER, machine.phase());
    }

    @Test
    public void opponentDeadFirstKeepsRunning() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);

        machine.onPeerDead(opponent(150, false));

        // 对手死了但自己还活着：继续打，阶段仍是 RUNNING。
        assertEquals(BattlePhase.RUNNING, machine.phase());
        assertTrue(machine.isOpponentDead());
        assertEquals(1, recorder.peerDeads);
    }

    @Test
    public void selfDeadWhenOpponentAlreadyDeadWaitsForOver() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);
        machine.onPeerDead(opponent(150, false));

        machine.onSelfDead();

        // 两边都死了，只等服务端 OVER，不自己提前结束。
        assertEquals(BattlePhase.RUNNING, machine.phase());
        machine.onBattleOver(result("p1", "p2"));
        assertEquals(BattlePhase.OVER, machine.phase());
    }

    @Test
    public void opponentStateIgnoredBeforeStart() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = new BattleStateMachine(recorder);
        machine.onConnecting();
        machine.onConnected();

        machine.onOpponentState(opponent(100, true));

        assertEquals(0, recorder.opponentStates);
    }

    @Test
    public void startResetsFlagsForRematch() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);
        machine.onSelfDead();
        machine.onBattleOver(result("p2", "p1"));

        machine.onStart(3, 7L);

        assertEquals(BattlePhase.RUNNING, machine.phase());
        assertFalse(machine.isSelfDead());
        assertFalse(machine.isOpponentDead());
    }

    @Test
    public void disconnectFromAnyPhase() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);
        machine.onDisconnected();

        assertEquals(BattlePhase.DISCONNECTED, machine.phase());
    }

    @Test
    public void errorDoesNotChangePhase() {
        Recorder recorder = new Recorder();
        BattleStateMachine machine = running(recorder);

        machine.onError("ROOM_FULL", "房间已满");

        assertEquals(BattlePhase.RUNNING, machine.phase());
        assertEquals("ROOM_FULL", recorder.lastErrorCode);
    }

    // ==================== 工具 ====================

    private static BattleStateMachine running(Recorder recorder) {
        BattleStateMachine machine = new BattleStateMachine(recorder);
        machine.onConnecting();
        machine.onConnected();
        machine.onStart(2, 42L);
        return machine;
    }

    private static OpponentState opponent(int score, boolean alive) {
        return new OpponentState("p2", "对手", score, 100, 1, alive, 1000L);
    }

    private static BattleResult result(String winnerId, String loserId) {
        List<BattleResult.BattlePlayer> players = new ArrayList<>();
        players.add(new BattleResult.BattlePlayer(winnerId, "胜者", 300, 3, false, 30_000L, false));
        players.add(new BattleResult.BattlePlayer(loserId, "败者", 150, 1, false, 20_000L, false));
        return new BattleResult(winnerId, players);
    }

    private static final class Recorder implements BattleStateMachine.Listener {
        final List<BattlePhase> phases = new ArrayList<>();
        int overs;
        int peerDeads;
        int opponentStates;
        String lastErrorCode;
        long startSeed;

        @Override
        public void onPhaseChanged(BattlePhase phase) {
            phases.add(phase);
        }

        @Override
        public void onStart(int difficulty, long seed) {
            startSeed = seed;
        }

        @Override
        public void onOpponentState(OpponentState state) {
            opponentStates++;
        }

        @Override
        public void onPeerDead(OpponentState state) {
            peerDeads++;
        }

        @Override
        public void onPeerLeft() {
        }

        @Override
        public void onBattleOver(BattleResult result) {
            overs++;
        }

        @Override
        public void onError(String code, String message) {
            lastErrorCode = code;
        }
    }
}
