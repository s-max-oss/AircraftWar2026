package edu.hitsz.aircraftwar.ui.gameover;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.network.RankingApi;

/**
 * 结算页的数据任务：先把本局入库，再算“历史最佳”。
 *
 * <p>顺序不能反：先查旧最佳、再插入，才能判断本局是不是新纪录；查询与插入放在同一个
 * 单线程任务里，旋转屏幕时 ViewModel 不重建，也就不会重复入库。
 */
public class GameOverViewModel extends ViewModel {

    private static final String TAG = "GameOverViewModel";

    /** 结算页要展示的结果；bestScore 已包含本局。 */
    public static final class BestResult {
        public final int bestScore;
        public final boolean newRecord;
        public final boolean saved;

        BestResult(int bestScore, boolean newRecord, boolean saved) {
            this.bestScore = bestScore;
            this.newRecord = newRecord;
            this.saved = saved;
        }
    }

    private final MutableLiveData<BestResult> bestResult = new MutableLiveData<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    /** S5：日榜上传成功要把本地记录标记为已同步，所以仓库要在上传回调里可用。 */
    private final RecordRepository repository;
    /** 云榜只传一次；ViewModel 旋转不重建，页面重建也不会重复上传。 */
    private boolean cloudUploaded;
    /** S5：日榜同样只传一次。 */
    private boolean dailyUploaded;

    public GameOverViewModel(RecordRepository repository, GameRecord record) {
        this.repository = repository;
        // 先查旧最佳、再插入：顺序反了会把本局算进“历史最佳”，永远显示新纪录。
        // 两步放在同一个单线程任务里，避免查询与插入竞态；ViewModel 旋转不重建，
        // 所以配置变化不会重复插入（进程被杀重建的极端情况见 docs/05 §6）。
        executor.execute(() -> {
            int previousBest = 0;
            boolean saved = true;
            try {
                previousBest = repository.bestScore(record.getInitialDifficulty());
                repository.add(record);
            } catch (RuntimeException e) {
                Log.e(TAG, "保存记录失败", e);
                saved = false;
            }
            int best = Math.max(previousBest, record.getScore());
            boolean newRecord = saved && record.getScore() > previousBest;
            bestResult.postValue(new BestResult(best, newRecord, saved));
        });
    }

    public LiveData<BestResult> bestResult() {
        // 结算页只观察“最佳分/是否新纪录”，不直接碰数据库。
        return bestResult;
    }

    /**
     * S4：把本局成绩异步上传到云榜。
     *
     * <p>失败只记日志：本地 SQLite 已是真相源，云榜不可达不能让结算页报错或阻塞。
     */
    public void uploadIfNeeded(RankingApi api, String name, int score, int difficulty) {
        if (cloudUploaded) {
            return;
        }
        cloudUploaded = true;
        api.upload(name, score, difficulty, new RankingApi.ResultCallback<Boolean>() {
            @Override
            public void onSuccess(Boolean result) {
                Log.i(TAG, "云榜上传成功");
            }

            @Override
            public void onFailure(String message) {
                Log.w(TAG, "云榜上传失败: " + message);
            }
        });
    }

    @Override
    protected void onCleared() {
        // 用户立刻退出结算页时，已排队的入库任务仍允许跑完，不能丢成绩。
        executor.shutdown();
        super.onCleared();
    }

    /**
     * S5：把每日挑战成绩异步上传到"该日的全服日榜"。
     *
     * <p>与总榜上传相互独立：每日挑战会同时上总榜（既有行为）与日榜。
     * 上传成功后把本地记录标记为 {@code synced=1}；失败只记日志——本地已入库，
     * 下次进主菜单/每日挑战页会由 {@code DailyRankSync} 自动补传。
     */
    public void uploadDailyIfNeeded(RankingApi api, String day, String name, int score,
                                    int difficulty, long recordTime) {
        if (dailyUploaded || day == null || day.isEmpty()) {
            return;
        }
        dailyUploaded = true;
        api.uploadDaily(day, name, score, difficulty, new RankingApi.ResultCallback<Boolean>() {
            @Override
            public void onSuccess(Boolean result) {
                Log.i(TAG, "日榜上传成功 day=" + day);
                // 回调在主线程：DB 写入回单线程 Executor（页面可能已经销毁，shutdown 后忽略）。
                try {
                    executor.execute(() -> {
                        try {
                            repository.markDailySynced(day, recordTime);
                        } catch (RuntimeException e) {
                            Log.e(TAG, "标记日榜已同步失败", e);
                        }
                    });
                } catch (RuntimeException ignored) {
                    // ViewModel 已清理，记录保持 synced=0，交给下次补传。
                }
            }

            @Override
            public void onFailure(String message) {
                Log.w(TAG, "日榜上传失败 day=" + day + "（等待补传）: " + message);
            }
        });
    }
}
