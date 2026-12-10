package edu.hitsz.aircraftwar.ui.daily;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.network.CloudRank;
import edu.hitsz.aircraftwar.network.RankingApi;

/**
 * 每日挑战页的状态：今日日榜（HTTP）+ 我的今日最佳（本地 SQLite）。
 *
 * <p>两个数据源各管各的：
 * <ul>
 *   <li>日榜是全服数据，必须联网，失败只给横幅 + 重试；</li>
 *   <li>我的最佳来自本地库，走单线程 Executor（AGENTS §8：数据库不碰主线程），断网也能看。</li>
 * </ul>
 *
 * <p>为什么把"我的最佳"放本地：服务端日榜是所有人的，玩家想知道"我今天最好打到多少"，
 * 本地查询最快也最可靠；上传失败时它仍然在。
 */
public class DailyChallengeViewModel extends ViewModel {

    private static final String TAG = "DailyChallengeVM";
    private static final int LIMIT = 20;

    private final RecordRepository repository;
    private final RankingApi api;
    /** 当前日键；跨 0 点由页面调 {@link #switchDay(String)} 更新。 */
    private String day;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private final MutableLiveData<List<GameRecord>> items =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<String> error = new MutableLiveData<>(null);
    private final MutableLiveData<Integer> myBest = new MutableLiveData<>(0);

    public DailyChallengeViewModel(RecordRepository repository, RankingApi api, String day) {
        this.repository = repository;
        this.api = api;
        this.day = day;
    }

    public String day() {
        return day;
    }

    public LiveData<List<GameRecord>> items() {
        return items;
    }

    public LiveData<Boolean> loading() {
        return loading;
    }

    public LiveData<String> error() {
        return error;
    }

    public LiveData<Integer> myBest() {
        return myBest;
    }

    /**
     * 离线补传：把断网期间打完、尚未上传的日榜记录逐条传上去。
     *
     * <p>放在 ViewModel 里而不是页面里：主菜单与每日挑战页都会触发，逻辑只写一份。
     */
    public void syncPending() {
        DailyRankSync.sync(repository, api);
    }

    /**
     * 跨 0 点换题：页面检测到日键变化后调用，之后 load() 拉取新一天的榜与修正。
     */
    public void switchDay(String newDay) {
        if (newDay == null || newDay.isEmpty() || newDay.equals(day)) {
            return;
        }
        day = newDay;
        load();
    }

    /** 拉今日日榜 + 查今日最佳；重试按钮也走这里。 */
    public void load() {        if (Boolean.TRUE.equals(loading.getValue())) {
            return;
        }
        loading.setValue(true);
        error.setValue(null);

        executor.execute(() -> {
            int best = -1;
            try {
                // 0 分也算"打过"：先看有没有记录，再取最高分；-1 表示今天还没打。
                if (repository.hasDailyRecord(day)) {
                    best = repository.dailyBestScore(day);
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "查询今日最佳失败 day=" + day, e);
            }
            myBest.postValue(best);
        });

        api.fetchDailyTop(day, LIMIT, new RankingApi.ResultCallback<List<CloudRank>>() {
            @Override
            public void onSuccess(List<CloudRank> ranks) {
                // 回调已由 RankingApi 切回主线程，可以直接 setValue。
                // 先写结果再关 loading：页面在 loading=false 时读到的是最终状态，不会闪一下。
                items.setValue(toRecords(ranks));
                loading.setValue(false);
            }

            @Override
            public void onFailure(String message) {
                error.setValue(message);
                loading.setValue(false);
            }
        });
    }

    /**
     * 日榜 DTO → {@link GameRecord}，复用 S3 的 {@code RecordListAdapter}。
     *
     * <p>云端没有击杀/时长，填 0；difficulty 用服务端返回的固定难度（普通）。
     */
    private static List<GameRecord> toRecords(List<CloudRank> ranks) {
        List<GameRecord> records = new ArrayList<>();
        for (CloudRank rank : ranks) {
            records.add(new GameRecord(0, rank.name(), rank.score(), 0, 0L,
                    rank.recordTime(), rank.difficulty(), rank.difficulty()));
        }
        return records;
    }

    @Override
    protected void onCleared() {
        executor.shutdown();
        super.onCleared();
    }
}
