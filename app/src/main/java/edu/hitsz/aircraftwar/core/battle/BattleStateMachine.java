package edu.hitsz.aircraftwar.core.battle;

/**
 * 联机对局状态机：把网络层解析出来的事件翻译成阶段与 UI 回调。
 *
 * <p>为什么要单独一个状态机：{@code GameFragment} 里同时有渲染线程、网络读线程、
 * 主线程三类事件，"自己死了但对手还没死"这类边界最容易写乱。把规则收在这里，
 * 网络层只负责收发，页面只负责展示，规则的 JVM 单测也不用起 Socket。
 *
 * <p>线程说明：本类不做线程切换，调用方（{@code BattleClient}）负责把所有事件
 * 投递到主线程后再进来；网络层只保证"同一时刻只有一个线程调它"。
 *
 * <p>阶段流转（"双方都死亡才结算"由这个图保证，页面不自己判断）：
 * <pre>
 *  DISCONNECTED ──connect()──▶ CONNECTING ──Socket 建好──▶ WAITING
 *  WAITING ──START──▶ RUNNING
 *  RUNNING ──自己阵亡且对手还活着──▶ ME_DEAD ──OVER──▶ OVER
 *  RUNNING ──自己阵亡时对手已死──▶ 不跳阶段，等服务端 OVER（两端同时结算）
 * </pre>
 */
public final class BattleStateMachine {

    public interface Listener {
        void onPhaseChanged(BattlePhase phase);

        void onStart(int difficulty);

        void onOpponentState(OpponentState state);

        void onPeerDead(OpponentState state);

        void onPeerLeft();

        void onBattleOver(BattleResult result);

        void onError(String code, String message);
    }

    private final Listener listener;

    private BattlePhase phase = BattlePhase.DISCONNECTED;
    private boolean selfDead;
    private boolean opponentDead;

    public BattleStateMachine(Listener listener) {
        this.listener = listener;
    }

    public BattlePhase phase() {
        return phase;
    }

    public boolean isSelfDead() {
        return selfDead;
    }

    public boolean isOpponentDead() {
        return opponentDead;
    }

    // ==================== 连接 ====================

    public void onConnecting() {
        moveTo(BattlePhase.CONNECTING);
    }

    public void onConnected() {
        moveTo(BattlePhase.WAITING);
    }

    public void onDisconnected() {
        moveTo(BattlePhase.DISCONNECTED);
    }

    // ==================== 对局 ====================

    public void onStart(int difficulty) {
        selfDead = false;
        opponentDead = false;
        moveTo(BattlePhase.RUNNING);
        listener.onStart(difficulty);
    }

    public void onOpponentState(OpponentState state) {
        if (phase == BattlePhase.RUNNING || phase == BattlePhase.ME_DEAD) {
            listener.onOpponentState(state);
        }
    }

    /** 对手阵亡：自己还活着就继续打（RUNNING），自己已死就等 OVER。 */
    public void onPeerDead(OpponentState state) {
        if (phase != BattlePhase.RUNNING && phase != BattlePhase.ME_DEAD) {
            return;
        }
        opponentDead = true;
        listener.onPeerDead(state);
        // 阶段不变：自己还活着 = RUNNING；自己已死 = ME_DEAD，等 OVER。
    }

    /** 自己阵亡：对手已死则等 OVER；否则进入 ME_DEAD 等待。 */
    public void onSelfDead() {
        if (phase != BattlePhase.RUNNING) {
            return;
        }
        selfDead = true;
        if (!opponentDead) {
            moveTo(BattlePhase.ME_DEAD);
        }
        // 对手已死：两边都死了，服务端马上广播 OVER，这里不提前改阶段。
    }

    public void onPeerLeft() {
        listener.onPeerLeft();
    }

    public void onBattleOver(BattleResult result) {
        moveTo(BattlePhase.OVER);
        listener.onBattleOver(result);
    }

    public void onError(String code, String message) {
        listener.onError(code, message);
    }

    private void moveTo(BattlePhase next) {
        if (phase == next) {
            return;
        }
        phase = next;
        listener.onPhaseChanged(next);
    }
}
