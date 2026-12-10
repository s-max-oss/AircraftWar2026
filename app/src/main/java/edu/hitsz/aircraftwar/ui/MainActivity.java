package edu.hitsz.aircraftwar.ui;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.network.BattleClient;
import edu.hitsz.aircraftwar.platform.audio.GameAudio;
import edu.hitsz.aircraftwar.platform.storage.RecordDaoFactory;
import edu.hitsz.aircraftwar.ui.common.WindowInsetsSupport;

/**
 * 单 Activity 宿主：三页由 Navigation 换成 Fragment（AGENTS §2 决策 9）。
 *
 * <p>迁移说明：S1 的 MainActivity 直接 {@code new GameView(this)} 承载游戏画面；
 * S2 起画面下沉到 {@code ui/game/GameFragment}，本类只剩三件事：沉浸式全屏、
 * 持有音频实例、持有记录仓库（S3）。
 *
 * <p>为什么音频放在 Activity 而不是 Fragment：{@link GameAudio} 里有两个 9MB 的
 * {@code MediaPlayer} 和一个 {@code SoundPool}。若挂在游戏页上，每次"结算 → 再来一局"
 * 都要重建一遍（还会在结算音还没播完时被 release 掐断）；挂在 Activity 上则一次创建、
 * 全程唯一，这同时也是"切后台不叠音"的结构性保证——**全局只有一套播放器**。
 * 释放点在 {@link #onDestroy()}，与进程同生共死。
 */
public class MainActivity extends AppCompatActivity {

    private GameAudio gameAudio;
    private RecordRepository recordRepository;
    private BattleClient battleClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyImmersiveMode();
        registerSafeAreaCallbacks();
        setContentView(R.layout.activity_main);
        gameAudio = new GameAudio(this);
        // 记录仓库挂在 Activity 上（与音频同一模式）：SQLiteOpenHelper 内部用 applicationContext，
        // 不会把页面带进静态字段；页面通过 records() 取。
        recordRepository = new RecordRepository(RecordDaoFactory.create(this));
    }

    /** 游戏画面铺满整屏（视口按屏幕比例注入）；系统栏隐藏，向上滑可临时唤出。 */
    private void applyImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    /**
     * S6：真机刘海安全区。各页布局里带 {@code insetContent} 标记的容器会吃到
     * {@link WindowInsetsSupport} 的 padding；背景 ImageView 保持通栏，内容位置不变。
     * 挂在 Fragment 生命周期上，7 个页面只写一处；对话框等没有标记的视图直接跳过。
     */
    private void registerSafeAreaCallbacks() {
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentViewCreated(@NonNull FragmentManager fm, @NonNull Fragment f,
                                                      @NonNull View v, @Nullable Bundle savedInstanceState) {
                        View content = v.findViewById(R.id.insetContent);
                        if (content != null) {
                            WindowInsetsSupport.applyToContent(content);
                        }
                    }
                }, true);
    }

    /** 全局唯一的音频门面。三个 Fragment 都从这里取，禁止各自 new。 */
    public GameAudio audio() {
        return gameAudio;
    }

    /** 全局唯一的记录仓库；排行榜、记录页、结算页共用。 */
    public RecordRepository records() {
        return recordRepository;
    }

    /**
     * 全局唯一的对战连接。
     *
     * <p>为什么挂在 Activity：大厅建立连接、游戏页收发消息、结算页收结果，
     * 跨 Fragment 必须同一条 Socket；连接断开或换一局时用 {@link #resetBattle()} 重建。
     * 监听者由页面自己 {@code setListener} 切换，Client 不持有页面。
     */
    public BattleClient battle() {
        if (battleClient == null || battleClient.isClosed()) {
            battleClient = new BattleClient(null);
        }
        return battleClient;
    }

    /** 关闭并丢弃当前连接；返回大厅、退出对局时调用。 */
    public void resetBattle() {
        if (battleClient != null) {
            battleClient.close();
            battleClient = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切后台：BGM 暂停并交还音频焦点（AGENTS §8 生命周期）
        gameAudio.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameAudio.onResume();
    }

    @Override
    protected void onDestroy() {
        resetBattle();
        gameAudio.release();
        super.onDestroy();
    }
}
