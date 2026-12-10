package edu.hitsz.aircraftwar.ui.daily;

import android.util.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.network.RankingApi;

/**
 * 每日挑战日榜的"离线补传"（S5 迭代 2）。
 *
 * <p>场景：断网也能打每日挑战（种子与修正本地可算），成绩先写入 SQLite 并标记
 * {@code synced=0}；等网络恢复（回主菜单或每日挑战页）时把未同步的记录逐条上传，
 * 成功后再标记 {@code synced=1}。这样"断网可玩、联网自动上榜"成立。
 *
 * <p>线程：查询/写入 SQLite 全在单线程 {@link ExecutorService} 里；OkHttp 回主线程后
 * 再丢回该 Executor 标记 synced，主线程不碰数据库（AGENTS §8）。
 *
 * <p>并发：进程级 {@link #SYNCING} 防止主菜单与每日挑战页同时触发造成重复上传；
 * 上传回调全部返回后才释放标志。极端情况下"服务端已收但客户端没收到响应"会重复一条，
 * 日榜本来就允许同一玩家多局上榜，这个代价可以接受。
 */
public final class DailyRankSync {

    private static final String TAG = "DailyRankSync";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean SYNCING = new AtomicBoolean(false);

    private DailyRankSync() {
    }

    public static void sync(RecordRepository repository, RankingApi api) {
        if (repository == null || api == null || !SYNCING.compareAndSet(false, true)) {
            return;
        }
        EXECUTOR.execute(() -> {
            List<GameRecord> pending;
            try {
                pending = repository.unsyncedDailyRecords();
            } catch (RuntimeException e) {
                Log.e(TAG, "查询待补传记录失败", e);
                SYNCING.set(false);
                return;
            }
            if (pending.isEmpty()) {
                SYNCING.set(false);
                return;
            }
            Log.i(TAG, "开始补传 " + pending.size() + " 条日榜记录");
            AtomicInteger remaining = new AtomicInteger(pending.size());
            for (GameRecord record : pending) {
                upload(repository, api, record, remaining);
            }
        });
    }

    private static void upload(RecordRepository repository, RankingApi api,
                               GameRecord record, AtomicInteger remaining) {
        api.uploadDaily(record.getDailyDay(), record.getName(), record.getScore(),
                record.getInitialDifficulty(), new RankingApi.ResultCallback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean result) {
                        // 回调在主线程：DB 写入回单线程 Executor，避免主线程碰 SQLite。
                        EXECUTOR.execute(() -> {
                            try {
                                repository.markDailySynced(
                                        record.getDailyDay(), record.getRecordTime());
                                Log.i(TAG, "补传成功 day=" + record.getDailyDay()
                                        + " score=" + record.getScore());
                            } catch (RuntimeException e) {
                                Log.e(TAG, "标记日榜已同步失败", e);
                            }
                            if (remaining.decrementAndGet() == 0) {
                                SYNCING.set(false);
                            }
                        });
                    }

                    @Override
                    public void onFailure(String message) {
                        Log.w(TAG, "补传失败 day=" + record.getDailyDay() + ": " + message);
                        if (remaining.decrementAndGet() == 0) {
                            SYNCING.set(false);
                        }
                    }
                });
    }
}
