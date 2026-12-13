package edu.hitsz.aircraftwar.core.battle;

/**
 * 联机对局阶段。
 *
 * <pre>
 * DISCONNECTED -> CONNECTING -> WAITING(房间未满) -> RUNNING -> OVER
 * 状态机还定义 RUNNING -> ME_DEAD -> OVER，但当前正式路径未调用 onSelfDead；
 * 自己死亡后的等待由 BattleSession 的局部标记与页面处理。
 * 任意阶段 -> DISCONNECTED(断线/服务端关闭)
 * </pre>
 *
 * <p>为什么要单独有 {@code ME_DEAD}：指导书要求"两方都死亡才结束"，
 * 自己死了不能立刻跳结算页，要停在画面上等对手也死亡（或超时/掉线）。
 */
public enum BattlePhase {
    /** 还没连或已断开。 */
    DISCONNECTED,
    /** Socket 正在连接。 */
    CONNECTING,
    /** 已连接、等对手加入（或快速匹配排队中）。 */
    WAITING,
    /** 对局进行中。 */
    RUNNING,
    /** 状态机预留的本机阵亡等待阶段；当前正式路径未进入。 */
    ME_DEAD,
    /** 已收到 OVER，可以跳结算页。 */
    OVER
}
