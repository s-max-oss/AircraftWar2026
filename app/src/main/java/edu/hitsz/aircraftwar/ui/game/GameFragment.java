package edu.hitsz.aircraftwar.ui.game;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.config.GameConfig;
import edu.hitsz.aircraftwar.core.logic.DailyChallenge;
import edu.hitsz.aircraftwar.core.logic.DailySeed;
import edu.hitsz.aircraftwar.core.logic.GameEvents;
import edu.hitsz.aircraftwar.core.logic.GameLogic;
import edu.hitsz.aircraftwar.core.logic.HardGame;
import edu.hitsz.aircraftwar.core.logic.NormalGame;
import edu.hitsz.aircraftwar.core.logic.SimpleGame;
import edu.hitsz.aircraftwar.databinding.FragmentGameBinding;
import edu.hitsz.aircraftwar.network.BattleClient;
import edu.hitsz.aircraftwar.platform.audio.GameAudio;
import edu.hitsz.aircraftwar.platform.render.GameRenderer;
import edu.hitsz.aircraftwar.platform.render.GameView;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.DifficultyLabels;

import java.util.Random;

/**
 * 游戏页：把 S1 的 {@code MainActivity} 内容（SurfaceView 组装 + 逻辑实例）搬成一个 Fragment。
 *
 * <p>三件事都在这里：
 * <ol>
 *   <li>按 {@code difficulty} 参数选 {@link SimpleGame}/{@link NormalGame}/{@link HardGame}（课件 p3 第 2 项）；</li>
 *   <li>实现 {@link GameEvents}，把 core 的事件翻译成平台层动作（音效 / BGM / 跳页）；</li>
 *   <li><b>Handler 回主线程</b>：{@link #onGameOver()} 发生在 game-loop 线程，直接 {@code navigate()}
 *       会抛 {@code CalledFromWrongThreadException}（课件 p29–p30 讲的就是这个），所以用
 *       {@code Handler(Looper.getMainLooper())} 把"跳结算页"投递回 UI 线程。</li>
 * </ol>
 *
 * <p>为什么结算前要等 2 秒：{@code game_over.wav} 长 2.09 秒，立刻跳页会把音效掐断；
 * 这 2 秒里画面上仍然停着 S1 画的 {@code GAME OVER}，正好当死亡停顿。
 */
public class GameFragment extends Fragment implements GameEvents {

    public static final String ARG_PLAYER_NAME = "playerName";
    public static final String ARG_DIFFICULTY = "difficulty";
    /** S4：联机模式标记；false/缺省就是原来的单机玩法。 */
    public static final String ARG_BATTLE = "battle";
    /** S4：自己的连接 ID，结算时用来判断胜负。 */
    public static final String ARG_PLAYER_ID = "playerId";
    /** S5：每日挑战标记与日榜键（yyyy-MM-dd，北京时间）。 */
    public static final String ARG_DAILY = "daily";
    public static final String ARG_DAILY_DAY = "dailyDay";
    /** S5 增强：联机对局种子；双方同一个 seed = 同一关。0 表示旧服务端未下发。 */
    public static final String ARG_BATTLE_SEED = "battleSeed";

    public static final int DIFFICULTY_SIMPLE = 1;
    public static final int DIFFICULTY_NORMAL = 2;
    public static final int DIFFICULTY_HARD = 3;

    /** 与 game_over.wav 时长（2.09s）对齐，宁可多等一点也不要截断。 */
    private static final long GAME_OVER_DELAY_MS = 2000L;

    private FragmentGameBinding binding;
    private GameView gameView;
    private GameLogic game;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private OnBackPressedCallback backCallback;
    private boolean paused;
    private boolean gameOverHandled;
    /** 因切后台而暂停：回前台自动续上；用户手动暂停的则不自动续。 */
    private boolean pausedByLifecycle;
    /** 结算时 App 在后台：先记下来，回前台再跳页。 */
    private boolean pendingGameOver;
    /** 联机结算参数：后台收到 OVER 时和 pendingGameOver 一起暂存。 */
    private Bundle pendingBattleArgs;

    // ===== S4 联机 =====
    private boolean battleMode;
    private BattleClient battleClient;
    private BattleSession battleSession;

    // ===== S5 每日挑战 =====
    private boolean dailyMode;
    private String dailyDay;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentGameBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ArcadeAccessibility.asButton(binding.btnResume);
        ArcadeAccessibility.asButton(binding.btnQuit);

        // 先读参数再建游戏：每日挑战要用参数里的种子构造 GameLogic（S5）。
        Bundle args = getArguments();
        dailyMode = args != null && args.getBoolean(ARG_DAILY, false);
        dailyDay = args == null ? null : args.getString(ARG_DAILY_DAY);
        if (dailyMode && (dailyDay == null || dailyDay.isEmpty())) {
            // 导航参数缺失时退化为"今天"，避免用 null 拼种子。
            dailyDay = DailySeed.todayKey();
        }
        battleMode = args != null && args.getBoolean(ARG_BATTLE, false);

        // 先注入视口再建游戏：逻辑画布"长高"到屏幕比例，战场铺满、不再上下留黑
        applyViewport();

        game = createGame();
        gameView = new GameView(requireContext());
        gameView.setGame(game);
        binding.gameContainer.addView(gameView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 每日挑战在顶部挂一条横幅：日期 + 今日修正，玩家一眼知道"这一局和平时不一样"。
        if (dailyMode) {
            DailyChallenge today = DailyChallenge.of(dailyDay);
            binding.textDailyBanner.setText(getString(R.string.game_daily_banner,
                    dailyDay, today.bannerText()));
            binding.textDailyBanner.setVisibility(View.VISIBLE);
        }

        // S6：战场铺满整屏，HUD 在渲染层里下移；每日挑战横幅排在 HUD 下方，避免盖住血条。
        final int bannerGap = Math.round(8f * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            int safeTop = insets.getInsets(WindowInsetsCompat.Type.displayCutout()
                    | WindowInsetsCompat.Type.systemBars()).top;
            int hudBottom = Math.round(GameRenderer.HUD_BOTTOM
                    * getResources().getDisplayMetrics().widthPixels
                    / (float) GameConfig.WINDOW_WIDTH);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams)
                    binding.textDailyBanner.getLayoutParams();
            lp.topMargin = safeTop + hudBottom + bannerGap;
            binding.textDailyBanner.setLayoutParams(lp);
            return insets;
        });

        binding.btnPause.setOnClickListener(v -> openPauseMenu());
        binding.btnResume.setOnClickListener(v -> resumeGame());
        binding.btnQuit.setOnClickListener(v -> quitToMenu());

        // 返回键：游戏中最怕"一按就退"，先弹暂停浮层让玩家选（AGENTS §8 生命周期）
        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (paused) {
                    resumeGame();
                } else if (!gameOverHandled) {
                    openPauseMenu();
                }
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), backCallback);

        // 开场：GameLogic.start() 会回调 onBgmStart()，BGM 从那里起
        game.start();

        if (battleMode) {
            setupBattle();
        }
    }

    // ==================== S4 联机 ====================

    /**
     * 接管大厅建立的连接。Socket 在 Activity 上，这里只换 listener，
     * 不重新建连——服务端房间是绑在连接上的，重连会丢房间。
     *
     * <p>对局内的网络行为（10 Hz 上报、阵亡等待、OVER 解析）都在
     * {@link BattleSession}，本页只负责把它映射到视图与导航。
     */
    private void setupBattle() {
        String playerId = getArguments() == null ? ""
                : getArguments().getString(ARG_PLAYER_ID, "");
        battleClient = ((MainActivity) requireActivity()).battle();
        battleSession = new BattleSession(new BattleSession.Host() {
            @Override
            public GameLogic gameLogic() {
                return game;
            }

            @Override
            public void onOpponentHud(int score, boolean alive) {
                if (gameView != null) {
                    gameView.setOpponentState(score, alive);
                }
            }

            @Override
            public void onPeerDeadHud(int score) {
                toast(getString(R.string.game_opponent_dead, score));
            }

            @Override
            public void onSelfDeadHud() {
                if (binding != null) {
                    binding.battleWaitOverlay.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onBattleOverArgs(Bundle battleArgs) {
                if (gameView != null) {
                    gameView.pause();
                }
                navigateToGameOver(battleArgs);
            }

            @Override
            public void onBattleClosed() {
                if (!battleMode) {
                    return;
                }
                toast(getString(R.string.game_disconnected));
                ((MainActivity) requireActivity()).resetBattle();
                NavHostFragment.findNavController(GameFragment.this)
                        .popBackStack(R.id.lobbyFragment, false);
            }

            @Override
            public void onBattleError(String code, String message) {
                toast(code + ": " + message);
            }
        }, battleClient, playerId);
        battleSession.start();
    }

    // ==================== 组装 ====================

    private GameLogic createGame() {
        Bundle args = getArguments();
        String playerName = args == null ? null : args.getString(ARG_PLAYER_NAME);
        if (playerName == null || playerName.isEmpty()) {
            playerName = getString(R.string.menu_default_player);
        }
        if (dailyMode) {
            // 每日挑战：固定普通难度 + 当日种子 + 今日修正。同一日期、同一难度，敌人出生、
            // 掉落与修正序列在所有设备上完全一致（DailySeed / DailyChallenge 都是纯 Java，单测覆盖）。
            return new NormalGame(playerName, this, DailySeed.randomFor(dailyDay),
                    DailyChallenge.of(dailyDay));
        }
        int difficulty = args == null ? DIFFICULTY_NORMAL : args.getInt(ARG_DIFFICULTY, DIFFICULTY_NORMAL);
        if (battleMode) {
            // 联机同种子：服务端 START 下发同一个 seed，两端生成同一关的敌机/掉落序列。
            long battleSeed = args == null ? 0L : args.getLong(ARG_BATTLE_SEED, 0L);
            Random random = battleSeed != 0L ? new Random(battleSeed) : new Random();
            Log.i("AircraftWar", "battle seed=" + battleSeed + " difficulty=" + difficulty);
            switch (difficulty) {
                case DIFFICULTY_SIMPLE:
                    return new SimpleGame(playerName, this, random);
                case DIFFICULTY_HARD:
                    return new HardGame(playerName, this, random);
                default:
                    return new NormalGame(playerName, this, random);
            }
        }
        switch (difficulty) {
            case DIFFICULTY_SIMPLE:
                return new SimpleGame(playerName, this);
            case DIFFICULTY_HARD:
                return new HardGame(playerName, this);
            default:
                return new NormalGame(playerName, this);
        }
    }

    /**
     * 把屏幕比例注入逻辑视口：宽仍 512，高度按屏高/屏宽换算（1080×2400 → 1138）。
     *
     * <p>为什么要这么做：桌面版是 512×768（2:3），手机是 9:20；沿用 768 只能 letterbox，
     * 上下各留 32% 的黑边。长高之后战场铺满，敌机从物理顶边出生、英雄机贴底边，
     * 飞机尺寸与碰撞判定都不变（宽度没动）。
     */
    private void applyViewport() {
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        if (metrics.widthPixels <= 0) {
            return;
        }
        int height = Math.round(GameConfig.WINDOW_WIDTH
                * (metrics.heightPixels / (float) metrics.widthPixels));
        GameConfig.setViewportHeight(height);
    }

    // ==================== 暂停 / 退出 ====================

    private void openPauseMenu() {
        if (paused || gameOverHandled || game.isGameOver()) {
            return;
        }
        paused = true;
        gameView.pause();
        audio().onPause();
        binding.textPauseScore.setText(String.valueOf(game.getScore()));
        binding.textPauseKills.setText(String.valueOf(game.getEnemiesKilled()));
        binding.textPauseDifficulty.setText(DifficultyLabels.of(requireContext(), game.getInitialDifficulty()));
        binding.pauseOverlay.setVisibility(View.VISIBLE);
    }

    private void resumeGame() {
        paused = false;
        binding.pauseOverlay.setVisibility(View.GONE);
        gameView.resume();
        if (!gameOverHandled) {
            audio().onResume();
        }
    }

    private void quitToMenu() {
        gameView.pause();
        audio().stopBgm();
        if (battleMode) {
            // 主动退出：通知服务端本局弃权，并丢弃这条连接。
            if (battleClient != null) {
                battleClient.leave();
            }
            ((MainActivity) requireActivity()).resetBattle();
        }
        NavHostFragment.findNavController(this).popBackStack(R.id.menuFragment, false);
    }

    // ==================== 生命周期 ====================

    @Override
    public void onPause() {
        super.onPause();
        // 绘制线程必须停：切后台还在跑就是白烧电，验收也会用 Logcat 里的 fps 日志抓这条
        gameView.pause();
        if (!paused && !gameOverHandled) {
            pausedByLifecycle = true;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (pausedByLifecycle && !paused && !gameOverHandled) {
            pausedByLifecycle = false;
            resumeGame();
        }
        if (pendingGameOver) {
            pendingGameOver = false;
            Bundle extra = pendingBattleArgs;
            pendingBattleArgs = null;
            navigateToGameOver(extra);
        }
    }

    @Override
    public void onDestroyView() {
        mainHandler.removeCallbacksAndMessages(null);
        if (battleSession != null) {
            battleSession.stop();
            battleSession = null;
        }
        if (backCallback != null) {
            backCallback.remove();
            backCallback = null;
        }
        if (gameView != null) {
            gameView.pause();
        }
        binding = null;
        super.onDestroyView();
    }

    // ==================== GameEvents：core → 平台层 ====================

    @Override
    public void onBgmStart() {
        audio().startBgm();
    }

    @Override
    public void onHit() {
        audio().playHit();
    }

    @Override
    public void onPowerUp() {
        audio().playPowerUp();
    }

    @Override
    public void onBomb() {
        audio().playBomb();
    }

    @Override
    public void onLevelUp(int level, int hpBonus, int powerBonus) {
        audio().playLevelUp(level);
    }

    @Override
    public void onBossBgmStart() {
        audio().playBossBgm();
    }

    @Override
    public void onBossBgmStop() {
        audio().stopBossBgm();
    }

    /**
     * 注意：本方法在 <b>game-loop 子线程</b>里被调用（{@code GameLogic.tick()} 内）。
     * 这里只做两件线程安全的事：放音效 + 往主线程投递消息；不碰任何 View。
     */
    @Override
    public void onGameOver() {
        audio().playGameOver();
        mainHandler.post(() -> {
            if (binding != null) {
                binding.btnPause.setVisibility(View.GONE);
            }
        });
        if (battleMode) {
            // 联机：自己死了不算结束，发 DEAD 后停在"等待对手"层，等服务端 OVER。
            mainHandler.post(() -> {
                if (battleSession != null) {
                    battleSession.selfDead();
                }
            });
        } else {
            mainHandler.postDelayed(this::showGameOver, GAME_OVER_DELAY_MS);
        }
    }

    // ==================== 跳结算页（主线程） ====================

    private void showGameOver() {
        navigateToGameOver(null);
    }

    private void navigateToGameOver(Bundle battleArgs) {
        if (gameOverHandled || binding == null || !isAdded()) {
            return;
        }
        if (!isResumed()) {
            // App 在后台时不跳页：回前台再跳，避免在不可见状态下改回退栈
            pendingGameOver = true;
            pendingBattleArgs = battleArgs;
            return;
        }
        gameOverHandled = true;
        gameView.pause();

        Bundle args = new Bundle();
        args.putString(ARG_PLAYER_NAME, game.getUserName());
        args.putInt(ARG_DIFFICULTY, game.getInitialDifficulty());
        args.putInt(GameOverArgs.SCORE, game.getScore());
        args.putInt(GameOverArgs.KILLS, game.getEnemiesKilled());
        args.putInt(GameOverArgs.DURATION_SEC, (int) (game.getGameTime() / 1000L));
        // finalLevel/gameTimeMs/recordTime 是 S3 记录用的原始数据；durationSec 只用于展示。
        // recordTime 在这里取一次，旋转/重建结算页时沿用同一时间，不会变成另一条记录。
        args.putInt(GameOverArgs.FINAL_LEVEL, game.getDifficultyLevel());
        args.putLong(GameOverArgs.GAME_TIME_MS, game.getGameTime());
        args.putLong(GameOverArgs.RECORD_TIME, System.currentTimeMillis());
        // S5 增强：本局最高连击（相邻击杀 ≤ 2s）。
        args.putInt(GameOverArgs.MAX_COMBO, game.getMaxCombo());
        // S5：把每日挑战标记与日榜键带到结算页，那里负责上传日榜。
        args.putBoolean(GameOverArgs.DAILY, dailyMode);
        if (dailyMode) {
            args.putString(GameOverArgs.DAILY_DAY, dailyDay);
        }
        if (battleArgs != null) {
            args.putAll(battleArgs);
        }
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_game_to_gameover, args);
    }

    private GameAudio audio() {
        return ((MainActivity) requireActivity()).audio();
    }

    private void toast(String message) {
        if (binding == null || !isAdded()) {
            return;
        }
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    /** 结算页参数名，避免 GameFragment / GameOverFragment 两边写字符串写错。 */
    public static final class GameOverArgs {
        public static final String SCORE = "score";
        public static final String KILLS = "kills";
        public static final String DURATION_SEC = "durationSec";
        public static final String FINAL_LEVEL = "finalLevel";
        public static final String GAME_TIME_MS = "gameTimeMs";
        public static final String RECORD_TIME = "recordTime";
        /** S5 增强：本局最高连击。 */
        public static final String MAX_COMBO = "maxCombo";
        public static final String PLAYER_NAME = ARG_PLAYER_NAME;
        public static final String DIFFICULTY = ARG_DIFFICULTY;
        // S4 联机结算
        public static final String BATTLE = ARG_BATTLE;
        public static final String BATTLE_OUTCOME = "battleOutcome";
        public static final String OPPONENT_NAME = "opponentName";
        public static final String OPPONENT_SCORE = "opponentScore";
        public static final String OPPONENT_OFFLINE = "opponentOffline";
        // S5 每日挑战结算
        public static final String DAILY = ARG_DAILY;
        public static final String DAILY_DAY = ARG_DAILY_DAY;

        private GameOverArgs() {
        }
    }
}
