package edu.hitsz.aircraftwar.platform.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import edu.hitsz.aircraftwar.R;

/**
 * 音效播放器：短促、可并发、低延迟，用 {@link SoundPool}。
 *
 * <p>迁移说明：替代桌面版 {@code SoundManager} 的 {@code Clip}（commit 50474cc）。
 * 桌面版每个音效一个 {@code Clip}、播前要 {@code stop()+setFramePosition(0)}，
 * 同一音效连续触发（扫射命中）时会被自己打断；SoundPool 用 stream 天然支持并发，
 * 这正是课件 p20「预加载解码，延迟低 / 支持并发播放」要讲的点。
 *
 * <p>{@code load} 是异步的：解码没完成就 play 会被静默丢弃，所以这里用
 * {@link SoundPool.OnLoadCompleteListener} 记账，只播已就绪的样本。
 *
 * @author hitsz
 */
public final class SfxPlayer {

    private static final String TAG = "AircraftWar";

    /** 同屏最多 8 个音效实例：够覆盖"连续命中 + 炸弹 + 升级"叠加，再多会互相盖住反而糊。 */
    private static final int MAX_STREAMS = 8;

    /** Android 短音效池：样本预解码后可低延迟、多流同时播放。 */
    private final SoundPool pool;
    /** resId → SoundPool 的 sampleId */
    private final Map<Integer, Integer> sampleIds = new HashMap<>();
    /** sampleId → resId，onLoadComplete 回调只给 sampleId */
    private final Map<Integer, Integer> sampleToRes = new HashMap<>();
    /** 已完成异步解码的 sampleId；不在集合中的样本不能安全 play。 */
    private final Set<Integer> readySamples = new HashSet<>();

    /** 当前左右声道统一音量，范围 0..1。 */
    private float volume;
    /** 总音乐开关同步到这里，关闭时直接丢弃音效请求。 */
    private boolean enabled = true;
    /** SoundPool 释放后不可复用，用标志阻止后续调用。 */
    private boolean released;

    public SfxPlayer(Context context, float volume) {
        // 保存设置层给出的初始音量。
        this.volume = volume;
        // AudioAttributes 描述“这是什么声音”，供系统选择合适的音量流和策略。
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        // Builder API 在创建时一次配置最大并发数和音频属性。
        pool = new SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(attributes)
                .build();
        pool.setOnLoadCompleteListener((soundPool, sampleId, status) -> {
            // load 只返回任务 id；真正可播放要等系统解码线程通过此回调报告 status=0。
            if (status == 0) {
                // 只有 status=0 的样本才加入就绪集合。
                readySamples.add(sampleId);
            } else {
                Log.w(TAG, "sfx: 加载失败 sampleId=" + sampleId + " status=" + status);
            }
        });

        // 构造阶段提交全部 load 任务，实际解码由 SoundPool 后台完成。
        load(context, R.raw.bullet_hit);
        load(context, R.raw.bomb_explosion);
        load(context, R.raw.get_supply);
        load(context, R.raw.game_over);
        load(context, R.raw.level_up_short);
        load(context, R.raw.level_up);
    }

    private void load(Context context, int resId) {
        // 第三个参数是兼容保留的 priority，现代 Android 不依据它调度；统一传 1。
        int sampleId = pool.load(context, resId, 1);
        // 播放入口拿的是 R.raw id，因此保存 resId 到 sampleId 的正向映射。
        sampleIds.put(resId, sampleId);
        // 反向映射保留资源身份，便于加载回调或诊断日志关联原始资源。
        sampleToRes.put(sampleId, resId);
    }

    /**
     * 播放一个音效。未就绪或已静音时静默返回——游戏音效允许丢帧，不允许阻塞渲染线程。
     */
    public void play(int resId) {
        if (!enabled || released) {
            return;
        }
        // 把业务层传入的 raw 资源 id 转成 SoundPool 内部分配的样本 id。
        Integer sampleId = sampleIds.get(resId);
        if (sampleId == null || !readySamples.contains(sampleId)) {
            return;
        }
        // 左/右音量相同；priority=1；loop=0 表示只播一次；rate=1f 表示原速。
        pool.play(sampleId, volume, volume, 1, 0, 1f);
    }

    public void setEnabled(boolean enabled) {
        // 不卸载样本，只切换请求入口；重新开启后无需再次解码。
        this.enabled = enabled;
    }

    public void setVolume(float volume) {
        // 新音量只影响之后创建的 stream；已在播放的极短音效无需追改。
        this.volume = Math.max(0f, Math.min(1f, volume));
    }

    public void release() {
        // 先置位防止释放过程中又接受新的 play 请求。
        released = true;
        // release 同时停止所有 stream 并释放 native 音频资源；之后不能再次 load/play。
        pool.release();
    }
}
