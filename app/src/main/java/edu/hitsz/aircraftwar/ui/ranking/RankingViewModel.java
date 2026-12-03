package edu.hitsz.aircraftwar.ui.ranking;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;

/**
 * 排行榜页的状态：当前筛选 + 查询结果。
 *
 * <p>数据库查询放在单线程 Executor；每次筛选变化用 {@link AtomicInteger} 发一个序号，
 * 只有最新一次结果能回写 LiveData，避免快速点筛选时旧结果覆盖新结果。
 */
public class RankingViewModel extends ViewModel {

    private static final String TAG = "RankingViewModel";

    /** 页面依赖仓库抽象，不直接持有 SQLiteDatabase 或 Cursor。 */
    private final RecordRepository repository;
    // 单线程队列让查询/删除严格按提交顺序执行，SQLite 不会被本页面并发访问。
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    /** 跨主线程/Executor 安全递增的查询版本号。 */
    private final AtomicInteger requestSeq = new AtomicInteger();
    private final MutableLiveData<List<GameRecord>> items =
            new MutableLiveData<>(Collections.emptyList());

    /** 主线程写、后台任务读取；volatile 保证筛选值对工作线程可见。 */
    private volatile int difficulty = RecordRepository.ALL_DIFFICULTIES;

    public RankingViewModel(RecordRepository repository) {
        // 保存依赖后立即加载“全部难度”初始列表。
        this.repository = repository;
        load();
    }

    public LiveData<List<GameRecord>> items() {
        // 页面只观察结果；Cursor、SQLiteDatabase 都不进 UI 层。
        return items;
    }

    public int currentDifficulty() {
        // Fragment 重建后用它恢复四个筛选胶囊的选中态。
        return difficulty;
    }

    public void selectDifficulty(int newDifficulty) {
        if (difficulty == newDifficulty) {
            // 重复点击当前筛选不提交无意义查询。
            return;
        }
        // 先更新筛选事实，再让 load 捕获这次请求值。
        difficulty = newDifficulty;
        load();
    }

    public void delete(GameRecord record) {
        // 删完立刻按当前筛选重查：排名/计数都由数据库重新算，不在内存里做“减一”。
        // execute 立即返回主线程；实际 SQL 在 Executor 的工作线程中运行。
        executor.execute(() -> {
            try {
                repository.remove(record.getId());
            } catch (RuntimeException e) {
                Log.e(TAG, "删除记录失败 id=" + record.getId(), e);
            }
            load();
        });
    }

    private void load() {
        // 每次筛选变化发一个序号；旧请求即使后返回也不能覆盖新筛选的结果。
        // seq 与 requested 都是本次请求快照，后台执行时不受之后点击直接篡改。
        int seq = requestSeq.incrementAndGet();
        int requested = difficulty;
        executor.execute(() -> {
            List<GameRecord> result;
            try {
                result = repository.ranking(requested);
            } catch (RuntimeException e) {
                Log.e(TAG, "查询排行榜失败 difficulty=" + requested, e);
                result = Collections.emptyList();
            }
            if (seq == requestSeq.get()) {
                // postValue：从 Executor 线程回主线程；setValue 只能在主线程调。
                items.postValue(result);
            }
            // 序号不一致说明用户已选择别的筛选；旧结果直接丢弃。
        });
    }

    @Override
    protected void onCleared() {
        // shutdown 允许已排队的查询跑完；shutdownNow 会中断，删除后重查可能被丢掉。
        executor.shutdown();
        super.onCleared();
    }
}
