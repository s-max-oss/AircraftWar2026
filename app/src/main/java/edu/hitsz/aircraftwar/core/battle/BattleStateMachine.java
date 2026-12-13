package edu.hitsz.aircraftwar.core.battle;

/**
 * 联机对局状态机：把连接和服务端事件翻译成阶段与 UI 回调。
 *
 * <p>为什么要单独一个状态机：{@code GameFragment} 里同时有渲染线程、网络读线程、
 * 主线程三类事件，"自己死了但对手还没死"这类边界最容易写乱。阶段转换写在这里，
 * 网络层只负责收发，规则的 JVM 单测也不用起 Socket。当前正式运行路径中，
 * 自己阵亡后的等待由 {@code BattleSession.selfDead()} 的局部标记和页面回调处理，
 * 尚未调用本类的 {@link #onSelfDead()}。
 *
 * <p>线程说明：本类不做线程切换，调用方（{@code BattleClient}）负责把所有事件
 * 投递到主线程后再进来；网络层只保证"同一时刻只有一个线程调它"。
 */
public final class BattleStateMachine {

    public interface Listener {
        void onPhaseChanged(BattlePhase phase);

        void onStart(int difficulty, long seed);

        void onOpponentState(OpponentState state);

        void onPeerDead(OpponentState state);

        void onPeerLeft();

        void onBattleOver(BattleResult result);

        void onError(String code, String message);
    }

    private final Listener listener;

    /** 当前连接/对局阶段；moveTo 负责更新并避免重复通知。 */
    private BattlePhase phase = BattlePhase.DISCONNECTED;
    /** 两人的死亡标记用于 onSelfDead 的规则分支；当前正式路径未调用该方法。 */
    private boolean selfDead;
    private boolean opponentDead;

    /** 接收阶段和对局事件的回调；BattleClient 传入 MainThreadListener 作页面转接。 */
    public BattleStateMachine(Listener listener) {
        this.listener = listener;
    }

    /** 供 BattleClient/页面查询最近一次 moveTo 设置的阶段。 */
    public BattlePhase phase() {
        return phase;
    }

    /** 返回本状态机的死亡标记；当前正式路径的本机死亡标记在 BattleSession。 */
    public boolean isSelfDead() {
        return selfDead;
    }

    /** 返回是否已处理对手的 PEER_DEAD；开局时清零。 */
    public boolean isOpponentDead() {
        return opponentDead;
    }

    // ==================== 连接 ====================

    /** BattleClient 发起 Socket 连接前调用，进入 CONNECTING。 */
    public void onConnecting() {
        moveTo(BattlePhase.CONNECTING);
    }

    /** Socket 连上后调用，进入 WAITING；此时尚未收到 START。 */
    public void onConnected() {
        moveTo(BattlePhase.WAITING);
    }

    /** 读循环结束时调用，进入 DISCONNECTED 并通知页面。 */
    public void onDisconnected() {
        moveTo(BattlePhase.DISCONNECTED);
    }

    // ==================== 对局 ====================

    /**
     * 收到 START 时进入 RUNNING，清空上一局死亡标记，并通知页面难度与种子。
     * 同 seed 只保证相同随机初始状态，不保证双方逐帧一致。
     *
     * @param seed 对局种子；0 表示旧服务端没下发，客户端自行随机
     */
    public void onStart(int difficulty, long seed) {
        selfDead = false;
        opponentDead = false;
        moveTo(BattlePhase.RUNNING);
        listener.onStart(difficulty, seed);
    }

    /** 只在对局进行中或本机已死等待时转发对手状态；其他阶段忽略迟到消息。 */
    public void onOpponentState(OpponentState state) {
        if (phase == BattlePhase.RUNNING || phase == BattlePhase.ME_DEAD) {
            listener.onOpponentState(state);
        }
    }

    /** PEER_DEAD 只记对手已死并通知页面；自己仍可继续打，结算要等 OVER。 */
    public void onPeerDead(OpponentState state) {
        if (phase != BattlePhase.RUNNING && phase != BattlePhase.ME_DEAD) {
            return;
        }
        opponentDead = true;
        listener.onPeerDead(state);
        // 阶段不变：自己还活着 = RUNNING；自己已死 = ME_DEAD，等 OVER。
    }

    /**
     * 状态机预留的本机死亡转移：对手未死则进入 ME_DEAD；两人已死也要等 OVER。
     * 当前正式代码没有调用本方法，BattleSession.selfDead() 自行停报并显示等待。
     */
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

    /** 对手离线时转发通知；胜负仍等待服务端发 OVER。 */
    public void onPeerLeft() {
        listener.onPeerLeft();
    }

    /** 收到服务端 OVER 才进入 OVER 并把服务端裁决结果交页面。 */
    public void onBattleOver(BattleResult result) {
        moveTo(BattlePhase.OVER);
        listener.onBattleOver(result);
    }

    /** 转发服务端 ERROR；页面决定如何展示，不在这里改阶段。 */
    public void onError(String code, String message) {
        listener.onError(code, message);
    }

    /** 阶段确实变化时才保存并回调，避免重复刷新同一状态。 */
    private void moveTo(BattlePhase next) {
        if (phase == next) {
            return;
        }
        phase = next;
        listener.onPhaseChanged(next);
    }
}
