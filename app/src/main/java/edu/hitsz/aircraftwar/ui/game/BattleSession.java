package edu.hitsz.aircraftwar.ui.game;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import edu.hitsz.aircraftwar.core.battle.BattlePhase;
import edu.hitsz.aircraftwar.core.battle.BattleProtocol;
import edu.hitsz.aircraftwar.core.battle.BattleResult;
import edu.hitsz.aircraftwar.core.battle.OpponentState;
import edu.hitsz.aircraftwar.core.logic.GameLogic;
import edu.hitsz.aircraftwar.network.BattleClient;

/**
 * 一局联机对战的会话：10 Hz 上报、自己阵亡等待、OVER 结算。
 *
 * <p>为什么从 {@code GameFragment} 里抽出来：页面本身要管渲染、暂停、音频、生命周期，
 * 再塞进网络计时器和胜负判断会突破 400 行上限，也不利于单测阅读。这里只做
 * "对局内网络行为"，页面通过 {@link Host} 收事件、决定怎么展示。
 *
 * <p>线程：所有入口都假定在主线程（{@link BattleClient} 已把回调切回主线程）；
 * 内部再 post 一次 handler 是为了让 10 Hz 计时器与页面生命周期解耦。
 *
 * <p>一局内的数据流（本类是把"页面状态"翻译成"协议报文"的那一层）：
 * <pre>
 *  GameLogic（本地 25Hz 逻辑）──每 100ms 读一次分数/血量──▶ STATE ──Socket──▶ 服务端
 *  服务端 OPPONENT ──▶ onOpponentState ──▶ host.onOpponentHud(分数,存活)
 *  自己阵亡 ──▶ DEAD 报文 + host.onSelfDeadHud()（页面进"等待对手"）
 *  两端都死 ──▶ 服务端 OVER ──▶ onBattleOver ──▶ 拼 Bundle ──▶ 结算页
 * </pre>
 */
public final class BattleSession implements BattleClient.Listener {

    public interface Host {
        /** 上报用的逻辑状态。 */
        GameLogic gameLogic();

        void onOpponentHud(int score, boolean alive);

        void onPeerDeadHud(int score);

        void onSelfDeadHud();

        /** 已算好 outcome/opponent 参数，页面直接拼导航 Bundle。 */
        void onBattleOverArgs(Bundle battleArgs);

        void onBattleClosed();

        void onBattleError(String code, String message);
    }

    private final Host host;
    private final BattleClient client;
    private final String playerId;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable stateSender = this::sendState;

    private boolean finished;
    private boolean selfDead;

    public BattleSession(Host host, BattleClient client, String playerId) {
        this.host = host;
        this.client = client;
        this.playerId = playerId == null ? "" : playerId;
    }

    public void start() {
        client.setListener(this);
        host.onOpponentHud(0, true);
        mainHandler.postDelayed(stateSender, BattleProtocol.STATE_INTERVAL_MS);
    }

    public void stop() {
        mainHandler.removeCallbacks(stateSender);
        if (client != null) {
            client.setListener(null);
        }
    }

    /** 自己阵亡：通知服务端，并让页面进"等待对手"。 */
    public void selfDead() {
        if (finished || selfDead) {
            return;
        }
        selfDead = true;
        client.sendDead();
        host.onSelfDeadHud();
    }

    public boolean isFinished() {
        return finished;
    }

    // ==================== 10 Hz 上报 ====================

    private void sendState() {
        if (finished || selfDead) {
            return;
        }
        GameLogic game = host.gameLogic();
        if (game == null || game.isGameOver()) {
            return;
        }
        client.sendState(game.getScore(), game.getHeroAircraft().getHp(),
                game.getEnemiesKilled(), true);
        mainHandler.postDelayed(stateSender, BattleProtocol.STATE_INTERVAL_MS);
    }

    // ==================== BattleClient.Listener ====================

    @Override
    public void onStart(int difficulty) {
        // 大厅已带着同一难度进页面。
    }

    @Override
    public void onOpponentState(OpponentState state) {
        host.onOpponentHud(state.score(), state.alive());
    }

    @Override
    public void onPeerDead(OpponentState state) {
        host.onOpponentHud(state.score(), false);
        host.onPeerDeadHud(state.score());
    }

    @Override
    public void onPeerLeft() {
        // 服务端会紧接着按当前分数结算并广播 OVER，页面等 OVER 即可。
    }

    @Override
    public void onBattleOver(BattleResult result) {
        if (finished) {
            return;
        }
        finished = true;
        mainHandler.removeCallbacks(stateSender);

        BattleResult.BattlePlayer opponent = null;
        for (BattleResult.BattlePlayer player : result.players()) {
            if (!player.playerId().equals(playerId)) {
                opponent = player;
            }
        }
        String outcome = result.isDraw() ? "draw"
                : (result.isWinner(playerId) ? "win" : "lose");

        Bundle args = new Bundle();
        args.putBoolean(GameFragment.GameOverArgs.BATTLE, true);
        args.putString(GameFragment.GameOverArgs.BATTLE_OUTCOME, outcome);
        args.putString(GameFragment.GameOverArgs.OPPONENT_NAME,
                opponent == null ? "" : opponent.name());
        args.putInt(GameFragment.GameOverArgs.OPPONENT_SCORE,
                opponent == null ? 0 : opponent.score());
        args.putBoolean(GameFragment.GameOverArgs.OPPONENT_OFFLINE,
                opponent != null && opponent.offline());
        host.onBattleOverArgs(args);
    }

    @Override
    public void onError(String code, String message) {
        host.onBattleError(code, message);
    }

    @Override
    public void onPhaseChanged(BattlePhase phase) {
        // 页面只关心 selfDead / OVER 两个节点，其余由状态机内部记录。
    }

    @Override
    public void onConnected() {
    }

    @Override
    public void onRoom(String roomId, String status, int playerCount) {
    }

    @Override
    public void onClosed() {
        if (!finished) {
            host.onBattleClosed();
        }
    }
}
