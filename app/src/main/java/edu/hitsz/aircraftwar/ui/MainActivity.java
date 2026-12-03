package edu.hitsz.aircraftwar.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.platform.audio.GameAudio;
import edu.hitsz.aircraftwar.platform.storage.RecordDaoFactory;

/**
 * 单 Activity 宿主：三页由 Navigation 换成 Fragment（AGENTS §2 决策 9）。
 *
 * <p>迁移说明：S1 的 MainActivity 直接 {@code new GameView(this)} 承载游戏画面；
 * S2 起画面下沉到 {@code ui/game/GameFragment}，本类只剩三件事：沉浸式全屏、
 * 持有音频实例、持有记录仓库（S3）。
 *
 * <p>为什么音频放在 Activity 而不是 Fragment：{@link GameAudio} 里的两首 BGM 合计约 9MB，另有
 * {@code MediaPlayer} 和一个 {@code SoundPool}。若挂在游戏页上，每次"结算 → 再来一局"
 * 都要重建一遍（还会在结算音还没播完时被 release 掐断）；挂在 Activity 上则一次创建、
 * 全程唯一，这同时也是"切后台不叠音"的结构性保证——**全局只有一套播放器**。
 * 释放点在 {@link #onDestroy()}，与 Activity 宿主的生命周期对齐。
 */
public class MainActivity extends AppCompatActivity {

    /** 跨 Fragment 复用的音频门面，生命周期与 Activity 一致。 */
    private GameAudio gameAudio;
    /** 跨 Fragment 复用的记录仓库，页面不直接依赖具体 DAO。 */
    private RecordRepository recordRepository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Activity 不是业务代码 new 出来的；系统根据 Manifest 创建实例，并在主线程回调 onCreate。
        super.onCreate(savedInstanceState);
        // 在加载布局前设置窗口策略，减少首帧先显示系统栏再隐藏的跳变。
        applyImmersiveMode();
        // activity_main 只包含 NavHost；后续页面实例由 Navigation 按 nav_graph 创建。
        setContentView(R.layout.activity_main);
        // Activity 的生命周期覆盖所有 Fragment，适合承载跨页面复用且需要统一释放的对象。
        gameAudio = new GameAudio(this);
        // 记录仓库挂在 Activity 上（与音频同一模式）：SQLiteOpenHelper 内部用 applicationContext，
        // 不会把页面带进静态字段；页面通过 records() 取。
        recordRepository = new RecordRepository(RecordDaoFactory.create(this));
    }

    /** 游戏画面铺满整屏（视口按屏幕比例注入）；系统栏隐藏，向上滑可临时唤出。 */
    private void applyImmersiveMode() {
        // false 表示内容可以延伸到系统栏区域；随后再隐藏系统栏，获得完整游戏视口。
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        // 同时隐藏状态栏和导航栏；兼容逻辑由 AndroidX 封装。
        controller.hide(WindowInsetsCompat.Type.systemBars());
        // 用户边缘滑动时仅临时显示系统栏，过一会自动恢复沉浸模式。
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    /** 全局唯一的音频门面。三个 Fragment 都从这里取，禁止各自 new。 */
    public GameAudio audio() {
        return gameAudio;
    }

    /** 全局唯一的记录仓库；排行榜、记录页、结算页共用。 */
    public RecordRepository records() {
        return recordRepository;
    }

    @Override
    protected void onPause() {
        super.onPause();
        // onPause 不只代表切后台；被弹窗遮挡、锁屏或失去焦点也会触发，所以这里只暂停、不释放。
        gameAudio.onPause();
    }

    @Override
    protected void onResume() {
        // 先让 AppCompat 恢复窗口/Fragment，再恢复本项目的音频状态。
        super.onResume();
        // GameAudio 会依据当前页面请求的曲目和静音设置决定是否真正播放。
        gameAudio.onResume();
    }

    @Override
    protected void onDestroy() {
        // release 是幂等的；配置变化或用户退出导致 Activity 销毁时，底层播放器必须交还系统资源。
        gameAudio.release();
        super.onDestroy();
    }
}
