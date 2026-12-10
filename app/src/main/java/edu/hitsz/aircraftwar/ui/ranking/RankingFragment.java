package edu.hitsz.aircraftwar.ui.ranking;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.databinding.FragmentRankingBinding;
import edu.hitsz.aircraftwar.network.NetworkConfig;
import edu.hitsz.aircraftwar.network.RankingApi;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.RecordListAdapter;
import edu.hitsz.aircraftwar.ui.common.SimpleViewModelFactory;

/**
 * 排行榜页：本地（SQLite）/ 云端（HTTP）两个数据源。
 *
 * <p>本地榜沿用 S3：难度筛选、第一名高亮、行末删除；云端榜只读（不能删别人的成绩），
 * 复用同一个 Adapter 但隐藏删除按钮。两个数据源各用一个 Adapter 实例，切换时换
 * {@code setAdapter}，避免"删了云端行"这种非法操作。
 *
 * <p>云端失败只在横幅提示，本地榜照常可用——本地 SQLite 始终是真相源。
 */
public class RankingFragment extends Fragment {

    private static final String PREFS = "lobby";
    private static final String KEY_HOST = "host";

    private FragmentRankingBinding binding;
    private RecordListAdapter localAdapter;
    private RecordListAdapter cloudAdapter;
    private RankingViewModel viewModel;
    private CloudRankViewModel cloudViewModel;
    private boolean cloudMode;
    private int localCount;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentRankingBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ArcadeAccessibility.asButton(binding.btnBack);
        ArcadeAccessibility.asSingleChoice(binding.chipAll);
        ArcadeAccessibility.asSingleChoice(binding.chipSimple);
        ArcadeAccessibility.asSingleChoice(binding.chipNormal);
        ArcadeAccessibility.asSingleChoice(binding.chipHard);
        ArcadeAccessibility.asSingleChoice(binding.chipLocal);
        ArcadeAccessibility.asSingleChoice(binding.chipCloud);

        binding.btnBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        RecordRepository repository = ((MainActivity) requireActivity()).records();
        viewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new RankingViewModel(repository)))
                .get(RankingViewModel.class);

        // 大厅手填过 IP 的话，云榜跟随同一个服务器；没填就用 BuildConfig 默认值。
        String host = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, NetworkConfig.defaultHost());
        cloudViewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new CloudRankViewModel(
                        new RankingApi(NetworkConfig.rankingBaseUrl(host)))))
                .get(CloudRankViewModel.class);

        localAdapter = new RecordListAdapter(requireContext(), true, this::deleteRecord, true);
        cloudAdapter = new RecordListAdapter(requireContext(), true, null, false, true);
        binding.listRanking.setAdapter(localAdapter);
        binding.listRanking.setEmptyView(binding.emptyState);

        viewModel.items().observe(getViewLifecycleOwner(), records -> {
            localCount = records.size();
            if (!cloudMode) {
                localAdapter.submit(records);
                binding.textCount.setText(getString(R.string.ranking_count, records.size()));
            }
        });
        cloudViewModel.items().observe(getViewLifecycleOwner(), records -> {
            if (cloudMode) {
                cloudAdapter.submit(records);
                binding.textCount.setText(getString(R.string.ranking_count, records.size()));
            }
        });
        cloudViewModel.loading().observe(getViewLifecycleOwner(), loading -> {
            if (!cloudMode) {
                return;
            }
            if (Boolean.TRUE.equals(loading)) {
                binding.textCloudError.setText(R.string.ranking_cloud_loading);
                binding.textCloudError.setVisibility(View.VISIBLE);
            } else if (cloudViewModel.error().getValue() == null) {
                binding.textCloudError.setVisibility(View.GONE);
            }
        });
        cloudViewModel.error().observe(getViewLifecycleOwner(), error -> {
            if (!cloudMode || error == null) {
                return;
            }
            binding.textCloudError.setText(getString(R.string.ranking_cloud_error, error)
                    + "\n" + getString(R.string.ranking_cloud_retry));
            binding.textCloudError.setVisibility(View.VISIBLE);
        });
        binding.textCloudError.setOnClickListener(v -> {
            if (cloudMode) {
                cloudViewModel.load();
            }
        });

        binding.chipLocal.setOnClickListener(v -> selectMode(false));
        binding.chipCloud.setOnClickListener(v -> selectMode(true));

        // 四个胶囊对应 0/1/2/3；0 是"全部"，与 RecordRepository.ALL_DIFFICULTIES 一致。
        binding.chipAll.setOnClickListener(v -> selectFilter(RecordRepository.ALL_DIFFICULTIES));
        binding.chipSimple.setOnClickListener(v -> selectFilter(1));
        binding.chipNormal.setOnClickListener(v -> selectFilter(2));
        binding.chipHard.setOnClickListener(v -> selectFilter(3));

        renderFilter(viewModel.currentDifficulty());
        selectMode(false);
    }

    private void selectMode(boolean cloud) {
        cloudMode = cloud;
        applyChip(binding.chipLocal, !cloud);
        applyChip(binding.chipCloud, cloud);
        // 云端榜只有一个全服榜，难度筛选没有意义。
        binding.filterRow.setVisibility(cloud ? View.GONE : View.VISIBLE);
        binding.listRanking.setAdapter(cloud ? cloudAdapter : localAdapter);
        binding.listRanking.setEmptyView(binding.emptyState);
        binding.textCloudError.setVisibility(View.GONE);
        if (cloud) {
            binding.textCount.setText(R.string.ranking_cloud);
            cloudViewModel.load();
        } else {
            binding.textCount.setText(getString(R.string.ranking_count, localCount));
        }
    }

    private void selectFilter(int difficulty) {
        renderFilter(difficulty);
        viewModel.selectDifficulty(difficulty);
    }

    private void renderFilter(int difficulty) {
        // 选中态同时改背景和 selected；读屏通过 ArcadeAccessibility 报告为 RadioButton。
        applyChip(binding.chipAll, difficulty == RecordRepository.ALL_DIFFICULTIES);
        applyChip(binding.chipSimple, difficulty == 1);
        applyChip(binding.chipNormal, difficulty == 2);
        applyChip(binding.chipHard, difficulty == 3);
    }

    private static void applyChip(TextView chip, boolean selected) {
        chip.setBackgroundResource(selected
                ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        chip.setSelected(selected);
    }

    private void deleteRecord(GameRecord record) {
        viewModel.delete(record);
        Toast.makeText(requireContext(), R.string.record_deleted, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onDestroyView() {
        // ViewBinding 持有整棵视图树；Fragment 视图销毁必须置空，否则页面不可见时仍持有 View。
        binding = null;
        localAdapter = null;
        cloudAdapter = null;
        super.onDestroyView();
    }
}
