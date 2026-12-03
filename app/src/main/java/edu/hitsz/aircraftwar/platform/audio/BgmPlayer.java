package edu.hitsz.aircraftwar.platform.audio;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.R;

/**
 * BGM 播放器：{@code bgm} 与 {@code bgm_boss} 两首互斥循环。
 *
 * <p>迁移说明：替代桌面版 {@code SoundManager} 里的 {@code javax.sound.sampled.Clip}
 * （commit 50474cc）。桌面版用 {@code Clip.loop(LOOP_CONTINUOUSLY)}，MediaPlayer 用
 * {@code setLooping(true)}，语义一致；桌面版按相对路径 {@code src/videos/*.wav} 读文件，
 * 在 APK 里必然失败，这里改走 {@code R.raw}（AGENTS §4 陷阱 3）。
 *
 * <p>为什么加载放到后台线程：两首 WAV 合计 9MB，进游戏时 {@code MediaPlayer.create}
 * 要建提取器 + 准备解码器，实测主线程上会吃掉几百毫秒——点"开始游戏"到画面出现会卡一下。
 * 这里改成后台建好、回主线程再播：调用方放心地在主线程 {@link #playNormal()}，还没准备好就先记账。
 *
 * <p>互斥规则来自 {@code 实验3.pdf} p22 注：「boss 机背景音乐出现时，要暂停游戏背景音乐」。
 * 因此任何时刻最多只有一首在播——这也是"切后台回来不叠音"的根因防线。
 *
 * @author hitsz
 */
public final class BgmPlayer {

    private static final String TAG = "AircraftWar";
    private static final String TRACK_NORMAL = "bgm";
    private static final String TRACK_BOSS = "bgm_boss";

    /** 只保存 Application Context，供后台加载器访问 raw 资源。 */
    private final Context appContext;
    /** 构造时读取的 BGM 音量，同时应用到左右声道。 */
    private final float volume;
    // MediaPlayer 创建在 loader 线程，字段接管与状态应用统一投递到主线程，避免加载完成竞态。
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /** 单线程加载器让两首大 WAV 顺序准备，避免并行抢占 I/O 与解码资源。 */
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        // 自定义线程名便于在 Profiler 中识别音频预热任务。
        Thread t = new Thread(r, "bgm-loader");
        // 守护线程不应单独阻止 JVM/测试进程退出。
        t.setDaemon(true);
        return t;
    });

    /** 普通战斗曲目的 MediaPlayer；异步加载完成前为 null。 */
    private MediaPlayer normalPlayer;
    /** Boss 曲目的 MediaPlayer；与普通曲目永不同时播放。 */
    private MediaPlayer bossPlayer;

    /** 期望播放的曲目；null 表示"不该有 BGM"。真实播放状态由 {@link #applyState()} 推导。 */
    private String desiredTrack;
    /** 用户总开关；false 时保留 desiredTrack，但真实播放器静音。 */
    private boolean enabled = true;
    /** 生命周期或音频焦点导致的临时暂停状态。 */
    private boolean paused;
    /** 终态标记；置位后所有状态应用都直接返回。 */
    private boolean released;

    public BgmPlayer(Context context, float volume) {
        // 转为 Application Context，异步任务完成得比 Activity 晚也不会泄漏页面。
        this.appContext = context.getApplicationContext();
        this.volume = volume;
    }

    /** 预热：后台创建两个 MediaPlayer，准备好后回主线程按当前期望状态补播。 */
    public void preloadAsync() {
        // MediaPlayer.create 会同步完成 prepare；放入单线程 Executor，避免首屏主线程被 WAV 解码准备阻塞。
        loader.execute(() -> {
            // 局部变量先只属于加载线程，尚未发布给其他方法使用。
            MediaPlayer normal = createLooping(R.raw.bgm);
            MediaPlayer boss = createLooping(R.raw.bgm_boss);
            // 回主线程发布播放器对象；若 Activity 已销毁，就立即释放刚创建的本地对象。
            mainHandler.post(() -> {
                if (released) {
                    releaseQuietly(normal);
                    releaseQuietly(boss);
                    return;
                }
                // 在同一个主线程任务中一次接管两首曲目，避免只准备好一半的中间状态。
                normalPlayer = normal;
                bossPlayer = boss;
                // 加载期间可能已经收到 play/pause，按最新字段补做真实播放动作。
                applyState();
            });
        });
    }

    public void playNormal() {
        // 只记录目标，不直接 start；互斥、静音和暂停都由 applyState 一次判断。
        desiredTrack = TRACK_NORMAL;
        paused = false;
        applyState();
    }

    public void playBoss() {
        // 把目标切成 Boss 后，applyState 会在同一轮暂停 normal、启动 boss。
        desiredTrack = TRACK_BOSS;
        paused = false;
        applyState();
    }

    /** 停止并回到"没有 BGM"的期望状态（游戏结束 / 退出游戏页）。 */
    public void stop() {
        // 清空目标后即使 Activity 再 onResume，也不会误恢复上一首曲目。
        desiredTrack = null;
        applyState();
    }

    /** 切后台：记住"本来在播"，回来时由 {@link #resume()} 恢复，避免重复 start 叠音。 */
    public void pause() {
        paused = true;
        applyState();
    }

    public void resume() {
        paused = false;
        applyState();
    }

    public void setEnabled(boolean enabled) {
        // 开关变化不清 desiredTrack，因此重新打开时能恢复当前场景应有的曲目。
        this.enabled = enabled;
        applyState();
    }

    /** 是否有"应该在播"的曲目。恢复播放前据此决定要不要重新申请音频焦点。 */
    public boolean hasDesiredTrack() {
        return desiredTrack != null;
    }

    public void release() {
        // 先置终态，任何并发到达主线程的任务都会选择释放局部播放器而非接管。
        released = true;
        // shutdownNow 阻止尚未开始的加载；已经完成的对象仍由下方 releaseQuietly 兜底。
        loader.shutdownNow();
        // 移除“加载完成后接管”等待任务，防止释放后再次把播放器挂回字段。
        mainHandler.removeCallbacksAndMessages(null);
        releaseQuietly(normalPlayer);
        releaseQuietly(bossPlayer);
        normalPlayer = null;
        bossPlayer = null;
    }

    // ==================== 内部 ====================

    /**
     * 把"期望状态"落成真实的 start/pause。所有入口都只改字段再调这里，
     * 保证"互斥 + 开关 + 暂停"三条规则只在一处推导，不会互相打架。
     */
    private void applyState() {
        if (released) {
            return;
        }
        // 三个条件同时成立才允许真实播放；任一不成立就暂停两首曲目。
        boolean shouldPlay = enabled && !paused && desiredTrack != null;
        // 每首播放器分别计算 play 布尔值，天然形成互斥关系。
        applyToPlayer(TRACK_NORMAL, normalPlayer, shouldPlay && TRACK_NORMAL.equals(desiredTrack));
        applyToPlayer(TRACK_BOSS, bossPlayer, shouldPlay && TRACK_BOSS.equals(desiredTrack));
    }

    private void applyToPlayer(String track, MediaPlayer player, boolean play) {
        if (player == null) {
            return; // 还在后台加载，加载完成会重新 applyState()
        }
        try {
            if (play) {
                // isPlaying 防止重复 start；重复 start 会扰乱日志并可能触发状态异常。
                if (!player.isPlaying()) {
                    // 两个参数分别是左、右声道音量，本项目保持居中。
                    player.setVolume(volume, volume);
                    player.start();
                    Log.i(TAG, "bgm: start " + track);
                }
            } else if (player.isPlaying()) {
                // pause 保留播放位置；从后台回来继续播放，不必重新 prepare。
                player.pause();
                Log.i(TAG, "bgm: pause " + track);
            }
        } catch (IllegalStateException e) {
            // MediaPlayer 状态机被系统回收（如播放设备切换）时会抛这个，重建交给下次 preload
            Log.w(TAG, "bgm: " + track + " 状态异常，忽略本次操作", e);
        }
    }

    private MediaPlayer createLooping(int resId) {
        // create(context, resId) 等价于 new + setDataSource + prepare 的便捷同步 API。
        MediaPlayer player = MediaPlayer.create(appContext, resId);
        if (player == null) {
            Log.e(TAG, "bgm: 资源创建失败 resId=" + resId);
            return null;
        }
        // BGM 播完自动从头循环，直到场景切换或生命周期暂停。
        player.setLooping(true);
        // 在首次 start 前预设音量，后续 applyToPlayer 还会重申一次当前值。
        player.setVolume(volume, volume);
        return player;
    }

    private static void releaseQuietly(MediaPlayer player) {
        if (player == null) {
            return;
        }
        try {
            // release 释放 native 解码器、文件句柄与音频输出资源。
            player.release();
        } catch (IllegalStateException ignored) {
            // release 本身失败没有补救手段
        }
    }
}
