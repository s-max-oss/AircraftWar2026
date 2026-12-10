package edu.hitsz.aircraftwar.ui.daily;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.logic.DailyChallenge;
import edu.hitsz.aircraftwar.core.logic.DailyDayTracker;
import edu.hitsz.aircraftwar.core.logic.DailySeed;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.databinding.FragmentDailyBinding;
import edu.hitsz.aircraftwar.network.NetworkConfig;
import edu.hitsz.aircraftwar.network.RankingApi;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.RecordListAdapter;
import edu.hitsz.aircraftwar.ui.common.SimpleViewModelFactory;
import edu.hitsz.aircraftwar.ui.game.GameFragment;

/**
 * 每日挑战页（S5）：今日题面（日期/修正）+ 全服日榜 + 开始挑战。
 *
 * <p>迭代 2 的三处变化：
 * <ul>
 *   <li>不再向玩家展示种子（内部实现细节），改为展示当天抽到的<strong>一条增益 + 一条减益</strong>；</li>
 *   <li><strong>断网也能玩</strong>：日榜拉不到只提示"离线模式，联网后自动上传"，开始按钮保持可用；</li>
 *   <li>回到页面时触发日榜补传 {@link DailyRankSync}，断网期间的战绩联网后自动上榜。</li>
 * </ul>
 *
 * <p>固定难度普通：日榜是"同一关"的排名，难度不同没有可比性。
 */
public class DailyChallengeFragment extends Fragment {

    /** 与大厅共用服务器地址（高级设置里改过 IP，这里跟着变）。 */
    private static final String PREFS = "lobby";
    private static final String KEY_HOST = "host";

    private FragmentDailyBinding binding;
    private RecordListAdapter adapter;
    private DailyChallengeViewModel viewModel;
    private String dayKey;
    /** 跨 0 点检测：停在页面过夜后回前台要换成新的一天。 */
    private DailyDayTracker dayTracker;
    private String playerName;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentDailyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ArcadeAccessibility.asButton(binding.btnBack);
        ArcadeAccessibility.asButton(binding.btnStart);

        // 日期在页面创建时定住；onResume 会用 DailyDayTracker 检查是否跨 0 点。
        dayTracker = new DailyDayTracker(DailySeed.todayKey());
        dayKey = dayTracker.currentDay();
        bindDay(dayKey);

        Bundle args = getArguments();
        playerName = args == null ? null : args.getString(GameFragment.ARG_PLAYER_NAME);
        if (playerName == null || playerName.isEmpty()) {
            playerName = getString(R.string.menu_default_player);
        }

        String host = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, NetworkConfig.defaultHost());
        RecordRepository repository = ((MainActivity) requireActivity()).records();
        viewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new DailyChallengeViewModel(
                        repository, new RankingApi(NetworkConfig.rankingBaseUrl(host)), dayKey)))
                .get(DailyChallengeViewModel.class);

        adapter = new RecordListAdapter(requireContext(), true, null, false);
        binding.listDaily.setAdapter(adapter);
        binding.listDaily.setEmptyView(binding.emptyState);
        binding.textCount.setText(getString(R.string.daily_count, 0));

        viewModel.items().observe(getViewLifecycleOwner(), records -> {
            adapter.submit(records);
            binding.textCount.setText(getString(R.string.daily_count, records.size()));
        });
        viewModel.myBest().observe(getViewLifecycleOwner(), best -> {
            if (best != null && best >= 0) {
                binding.textMyBest.setText(getString(R.string.daily_my_best, best));
            } else {
                binding.textMyBest.setText(R.string.daily_my_best_none);
            }
        });
        viewModel.loading().observe(getViewLifecycleOwner(), loading -> {
            if (Boolean.TRUE.equals(loading)) {
                showStatus(getString(R.string.daily_loading), false);
            } else if (viewModel.error().getValue() == null) {
                hideStatus();
            }
        });
        viewModel.error().observe(getViewLifecycleOwner(), error -> {
            if (error != null) {
                // 离线不拦人：日榜拉不到只说明"暂时看不到别人的成绩"，本地照常能打。
                showStatus(getString(R.string.daily_offline), true);
            }
        });

        binding.textStatus.setOnClickListener(v -> viewModel.load());
        binding.btnBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());
        binding.btnStart.setOnClickListener(v -> startChallenge());

        // 进页面就拉一次今日日榜 + 我的今日最佳；重试按钮走同一个 load()。
        viewModel.load();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding == null) {
            return;
        }
        // 停在页面过夜：0 点后回前台，日期、修正、日榜、今日最佳一起换到新一天。
        if (dayTracker != null && dayTracker.refresh(DailySeed.todayKey())) {
            dayKey = dayTracker.currentDay();
            bindDay(dayKey);
            viewModel.switchDay(dayKey);
        }
        // 回到页面刷新日榜，同时把断网期间打完的记录补传上去。
        viewModel.load();
        viewModel.syncPending();
    }

    /** 把某一天的日期与修正写到题面卡上；进页面与跨 0 点刷新复用。 */
    private void bindDay(String day) {
        binding.textDay.setText(day);
        DailyChallenge today = DailyChallenge.of(day);
        binding.textBuffName.setText(today.buff().displayName());
        binding.textBuffDesc.setText(today.buff().description());
        binding.textDebuffName.setText(today.debuff().displayName());
        binding.textDebuffDesc.setText(today.debuff().description());
    }

    private void showStatus(String message, boolean clickable) {
        if (binding == null) {
            return;
        }
        binding.textStatus.setText(message);
        binding.textStatus.setVisibility(View.VISIBLE);
        binding.textStatus.setClickable(clickable);
    }

    private void hideStatus() {
        if (binding == null) {
            return;
        }
        binding.textStatus.setVisibility(View.GONE);
    }

    private void startChallenge() {
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        // 固定普通难度 + 固定种子：这两个是"全员同一关"的前提；今日修正由 day 确定性派生。
        args.putInt(GameFragment.ARG_DIFFICULTY, DailySeed.CHALLENGE_DIFFICULTY);
        args.putBoolean(GameFragment.ARG_DAILY, true);
        args.putString(GameFragment.ARG_DAILY_DAY, dayKey);
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_daily_to_game, args);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        adapter = null;
        super.onDestroyView();
    }
}
