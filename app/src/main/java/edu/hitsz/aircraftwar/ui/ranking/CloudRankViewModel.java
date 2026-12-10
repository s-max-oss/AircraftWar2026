package edu.hitsz.aircraftwar.ui.ranking;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.network.CloudRank;
import edu.hitsz.aircraftwar.network.RankingApi;

/**
 * 云端榜状态：拉取失败只给横幅，不影响本地榜。
 *
 * <p>服务端返回的是 {@code {name,score,difficulty,recordTime}}，这里转成
 * {@link GameRecord} 复用 S3 的 {@code RecordListAdapter}——少一个 Adapter；
 * 击杀数/时长没有对应字段，Adapter 的云端模式改显示上传时间。
 */
public class CloudRankViewModel extends ViewModel {

    private static final int LIMIT = 20;

    private final RankingApi api;
    private final MutableLiveData<List<GameRecord>> items =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<String> error = new MutableLiveData<>(null);

    public CloudRankViewModel(RankingApi api) {
        this.api = api;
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

    public void load() {
        if (Boolean.TRUE.equals(loading.getValue())) {
            return;
        }
        loading.setValue(true);
        error.setValue(null);
        api.fetchTop(LIMIT, new RankingApi.ResultCallback<List<CloudRank>>() {
            @Override
            public void onSuccess(List<CloudRank> ranks) {
                // 回调已由 RankingApi 切回主线程，可以直接 setValue。
                loading.setValue(false);
                items.setValue(toRecords(ranks));
            }

            @Override
            public void onFailure(String message) {
                loading.setValue(false);
                error.setValue(message);
            }
        });
    }

    private static List<GameRecord> toRecords(List<CloudRank> ranks) {
        List<GameRecord> records = new ArrayList<>();
        for (CloudRank rank : ranks) {
            records.add(new GameRecord(0, rank.name(), rank.score(), 0, 0L,
                    rank.recordTime(), rank.difficulty(), rank.difficulty()));
        }
        return records;
    }
}
