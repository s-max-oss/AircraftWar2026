package edu.hitsz.aircraftwar.ui.record;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;

/**
 * 记录页状态：全部记录、删除、清空，以及 debug 构建的 1000 条造数。
 *
 * <p>造数走 {@link RecordRepository#addAll}，底层是一次事务——这也是课件 p16
 * “批量写入放进事务”的实测场景（逐条 insert 一千次会明显卡）。
 */
public class RecordViewModel extends ViewModel {

    private static final String TAG = "RecordViewModel";

    /** 存储操作统一从仓库进入，ViewModel 不依赖 SQLite 具体类。 */
    private final RecordRepository repository;
    /** 单线程队列顺序执行查、删、清空、批量插入，且不阻塞主线程。 */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    /** 默认空列表让页面刚建立时就有可渲染状态，不必处理 null。 */
    private final MutableLiveData<List<GameRecord>> items =
            new MutableLiveData<>(Collections.emptyList());

    public RecordViewModel(RecordRepository repository) {
        // 构造即排队首次查询，页面开始观察后会收到数据库真实结果。
        this.repository = repository;
        load();
    }

    public LiveData<List<GameRecord>> items() {
        // 页面只拿结果；Adapter 不碰 Cursor/数据库。
        return items;
    }

    public void delete(GameRecord record) {
        // 点击事件在主线程触发，execute 立即返回，SQL 在工作线程执行。
        executor.execute(() -> {
            try {
                // 使用数据库稳定主键删除，不受当前列表排序和位置变化影响。
                repository.remove(record.getId());
            } catch (RuntimeException e) {
                Log.e(TAG, "删除记录失败 id=" + record.getId(), e);
            }
            // 无论删除成功或失败都重查，页面最终与数据库事实保持一致。
            load();
        });
    }

    public void clearAll() {
        // 清空后重新查一次，让页面看到真实的 0 条，而不是在 Adapter 里手动 clear。
        executor.execute(() -> {
            try {
                // clear 的 null selection 删除全部行但不删除表结构。
                repository.clear();
            } catch (RuntimeException e) {
                Log.e(TAG, "清空记录失败", e);
            }
            load();
        });
    }

    /** 仅 debug 构建的造数入口；一次事务写入，用于验证 1000 条滚动与排序。 */
    public void seedSamples(int count) {
        executor.execute(() -> {
            // 预设容量避免添加 count 条时反复扩容底层数组。
            List<GameRecord> batch = new ArrayList<>(count);
            // 所有测试记录以同一个当前时刻为基准，再逐条向过去错开一分钟。
            long now = System.currentTimeMillis();
            for (int i = 0; i < count; i++) {
                // 取模让三档难度均匀分布，1000 条时分别约 333 条。
                int initialDifficulty = 1 + (i % 3);
                // 终局等级独立于开局难度，覆盖数据库两个字段不相等的情况。
                int finalLevel = 1 + (i % 5);
                // 确定性公式产生可重复且有乱序空间的分数/击杀/时长。
                int score = 50 + (i * 37) % 950;
                int kills = 1 + (i * 13) % 40;
                long gameTime = (20L + (i % 300)) * 1000L;
                long recordTime = now - (long) i * 60_000L;
                // 固定三位编号便于截图核对首尾记录。
                String name = String.format(Locale.CHINA, "测试%03d", i % 1000);
                // id=0 等待 SQLite 批量插入后回写自增主键。
                batch.add(new GameRecord(0, name, score, kills, gameTime,
                        recordTime, finalLevel, initialDifficulty));
            }
            try {
                // Repository 保留批量语义，SQLite DAO 会把整批放进一个事务。
                repository.addAll(batch);
            } catch (RuntimeException e) {
                Log.e(TAG, "批量造数失败", e);
            }
            load();
        });
    }

    private void load() {
        // load 也进入同一个队列；从删除任务内部调用时，会自然排在删除之后执行。
        executor.execute(() -> {
            // result 在所有分支都赋值，最后统一 post 给 UI。
            List<GameRecord> result;
            try {
                result = repository.all();
            } catch (RuntimeException e) {
                Log.e(TAG, "查询全部记录失败", e);
                // 查询失败展示空态而不是让异常杀死 Executor 线程。
                result = Collections.emptyList();
            }
            // 后台线程不能 setValue；postValue 会切回主线程再通知观察者。
            items.postValue(result);
        });
    }

    @Override
    protected void onCleared() {
        // 允许已排队的插入/删除跑完，避免页面退出时丢操作。
        executor.shutdown();
        super.onCleared();
    }
}
