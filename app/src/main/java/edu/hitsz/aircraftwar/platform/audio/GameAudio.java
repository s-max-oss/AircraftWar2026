package edu.hitsz.aircraftwar.platform.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import edu.hitsz.aircraftwar.R;

/**
 * 游戏音频门面：把"BGM 切歌 / 音效触发 / 音乐开关 / 音频焦点 / 生命周期"收在一处。
 *
 * <p>对应 {@code 实验3.pdf} p21「封装音频管理类」：音频逻辑与 Activity/Fragment 解耦，
 * 由 {@code ui} 层只调语义方法（{@code startBgm()}、{@code playHit()}…），
 * 不直接碰 {@code MediaPlayer}/{@code SoundPool}（AGENTS §7 铁律 2）。
 *
 * <p>课件按 {@code MyMediaPlayer}/{@code MySoundPool} 两个类讲，本工程拆得更细一层：
 * {@link AudioSettings}（偏好） + {@link BgmPlayer}（MediaPlayer） + {@link SfxPlayer}（SoundPool）
 * + 本类（门面 + 焦点）。答辩说法：职责跟课件一一对应，只是把"偏好持久化"和"焦点管理"
 * 从播放器里拿出来，避免一个类既管文件又管系统策略。
 *
 * @author hitsz
 */
public final class GameAudio {

    private static final String TAG = "AircraftWar";

    /** 系统音频服务，用于与其他应用协调播放权。 */
    private final AudioManager audioManager;
    /** SharedPreferences 设置入口。 */
    private final AudioSettings settings;
    /** 适合长音乐、循环播放的 MediaPlayer 封装。 */
    private final BgmPlayer bgm;
    /** 适合短音效、并发播放的 SoundPool 封装。 */
    private final SfxPlayer sfx;

    /** 焦点变化回调指定在 Android 主线程处理，避免跨线程修改播放器状态。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /** API 26+ 的焦点请求对象，集中描述用途、策略和监听器。 */
    private AudioFocusRequest focusRequest;
    /** 记录本应用当前是否持有焦点，避免重复申请/归还。 */
    private boolean focusHeld;
    /** 因被别的应用抢焦点而暂停；回焦时据此决定要不要恢复，避免"用户自己暂停"被误恢复。 */
    private boolean pausedByFocusLoss;
    private boolean released;

    public GameAudio(Context context) {
        // 只向长生命周期对象保存 applicationContext，避免 Activity 因播放器未释放而泄漏。
        Context app = context.getApplicationContext();
        // AudioManager 是系统服务代理；取不到时后续焦点方法会安全降级为不申请。
        audioManager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        // 先建设置层，再用持久化音量初始化两个播放器。
        settings = new AudioSettings(app);
        bgm = new BgmPlayer(app, settings.bgmVolume());
        sfx = new SfxPlayer(app, settings.sfxVolume());
        // 构造时立刻应用上次保存的总开关，防止静音用户听到启动瞬间声音。
        applyMusicEnabled(settings.isMusicEnabled());
        // 大 BGM 异步预热；短音效在 SfxPlayer 构造器中已提交异步 load。
        bgm.preloadAsync();
        // 焦点请求只创建一次，后续开局/暂停重复使用同一对象。
        focusRequest = buildFocusRequest();
    }

    // ==================== 偏好 ====================

    public boolean isMusicEnabled() {
        // 每次从持久化设置读取，菜单开关与实际保存值保持一致。
        return settings.isMusicEnabled();
    }

    /** 音乐开关。关掉立即静音；打开时如果还在游戏里，BGM 会自己接回来（BgmPlayer 记着期望曲目）。 */
    public void setMusicEnabled(boolean enabled) {
        // 先持久化，再同步两个真实播放器；杀进程重开仍能恢复选择。
        settings.setMusicEnabled(enabled);
        applyMusicEnabled(enabled);
    }

    private void applyMusicEnabled(boolean enabled) {
        // 一个 UI 开关同时控制长音乐与短音效，符合本项目“音乐总开关”定义。
        bgm.setEnabled(enabled);
        sfx.setEnabled(enabled);
    }

    // ==================== 游戏内语义 ====================

    /** 开局：申请音频焦点并起普通 BGM。 */
    public void startBgm() {
        // 先尝试取得系统播放权，再记录普通曲目为期望状态。
        requestFocus();
        bgm.playNormal();
    }

    /** Boss 出场：切 Boss BGM（普通 BGM 由 BgmPlayer 自动暂停，课件 p22 注）。 */
    public void playBossBgm() {
        bgm.playBoss();
    }

    /** Boss 被击落：切回普通 BGM。 */
    public void stopBossBgm() {
        bgm.playNormal();
    }

    public void playHit() {
        sfx.play(R.raw.bullet_hit);
    }

    public void playPowerUp() {
        sfx.play(R.raw.get_supply);
    }

    public void playBomb() {
        sfx.play(R.raw.bomb_explosion);
    }

    /**
     * 升级音效：每 5 级用长音（{@code level_up}），其余用短音（{@code level_up_short}）。
     *
     * <p>桌面版 {@code SoundManager.playLevelUpSound()} 实际播的是 {@code gameOverClip}——历史缺陷。
     * 音频层是 S2 新写的代码，这里按资源本意选曲，不复制缺陷（见 {@code docs/04} §3）。
     */
    public void playLevelUp(int level) {
        // 三元表达式只选择资源，具体异步就绪与播放由 SfxPlayer 处理。
        sfx.play(level % 5 == 0 ? R.raw.level_up : R.raw.level_up_short);
    }

    /** 游戏结束：停 BGM，放结算音。 */
    public void playGameOver() {
        // 先停循环音乐，让结算短音效成为唯一前景声音。
        bgm.stop();
        sfx.play(R.raw.game_over);
        // 结算音效不需要长期占有焦点，播放请求发出后即可归还。
        abandonFocus();
    }

    /** 中途退出游戏页：只停 BGM，不播结算音。 */
    public void stopBgm() {
        bgm.stop();
        abandonFocus();
    }

    // ==================== 生命周期 ====================

    /** 游戏页 {@code onPause}：暂停 BGM、交还音频焦点。不释放资源，回前台要能接着放。 */
    public void onPause() {
        bgm.pause();
        abandonFocus();
    }

    /** 游戏页 {@code onResume}：重新申请焦点并恢复 BGM（只在原本就该有声时）。 */
    public void onResume() {
        // 没有"该播的曲目"时（例如停在主菜单）不要抢焦点，否则会打断用户正在播的音乐
        if (bgm.hasDesiredTrack()) {
            requestFocus();
        }
        bgm.resume();
    }

    /** Activity 最终销毁：释放播放器与 SoundPool（AGENTS §8 生命周期）。重复调用安全。 */
    public void release() {
        if (released) {
            // 幂等保护：Activity 生命周期边界异常重复调用也不会二次 release。
            return;
        }
        released = true;
        abandonFocus();
        mainHandler.removeCallbacksAndMessages(null);
        bgm.release();
        sfx.release();
    }

    // ==================== 音频焦点 ====================

    private AudioFocusRequest buildFocusRequest() {
        // AudioAttributes 告诉系统这是游戏音乐，系统据此决定音量通道与焦点策略。
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        // AUDIOFOCUS_GAIN 表示游戏在前台期间需要持续焦点，而非一次性提示音。
        return new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                // 被别的应用短暂占用时直接暂停，比"压低音量继续放"更符合游戏预期
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::onFocusChange, mainHandler)
                .build();
    }

    private void requestFocus() {
        if (released || focusHeld || audioManager == null) {
            return;
        }
        // 申请结果可能被拒绝；游戏逻辑不依赖音频，因此拒绝时只保持无声，不阻塞开局。
        int result = audioManager.requestAudioFocus(focusRequest);
        // 只有系统明确返回 GRANTED 才把本地状态记为持有。
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        Log.i(TAG, "audio focus: request -> " + (focusHeld ? "granted" : "denied"));
    }

    private void abandonFocus() {
        if (!focusHeld || audioManager == null) {
            return;
        }
        // 主动交还焦点，使其他音乐应用可以恢复正常音量或继续播放。
        audioManager.abandonAudioFocusRequest(focusRequest);
        // 与系统调用同步清理本地标志，下一次开局才允许重新申请。
        focusHeld = false;
    }

    private void onFocusChange(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                // 丢焦点一律先停：游戏音效压不住会显得很脏，回来再续上
                // 三种 loss 都走统一暂停策略，并记住是系统原因而非用户原因。
                pausedByFocusLoss = true;
                focusHeld = false;
                bgm.pause();
                Log.i(TAG, "audio focus: loss(" + change + ") -> bgm paused");
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                // 系统通知重新获得焦点，更新本地事实。
                focusHeld = true;
                if (pausedByFocusLoss) {
                    // 只恢复由焦点丢失造成的暂停；用户手动暂停不会置此标志。
                    pausedByFocusLoss = false;
                    bgm.resume();
                    Log.i(TAG, "audio focus: gain -> bgm resumed");
                }
                break;
            default:
                break;
        }
    }
}
