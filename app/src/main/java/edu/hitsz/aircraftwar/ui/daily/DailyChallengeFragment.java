package edu.hitsz.aircraftwar.ui.daily;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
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
 * 每日挑战页（S5 / 实验六）：今日题面 + 全服日榜 + 开始挑战。
 *
 * <p>关键交互：
 * <ul>
 *   <li>日期与种子<strong>本地按北京时间算</strong>（{@link DailySeed}），和后端
 *       {@code GET /api/daily/seed} 同算法；页面上的种子可以直接和 curl 结果对照。</li>
 *   <li>日榜拉取失败 → 开始按钮置灰并显示原因，点横幅重试；拉取成功自动恢复。</li>
 *   <li>固定难度普通：日榜是"同一关"的排名，难度不同没有可比性。</li>
 * </ul>
 *
 * <p>为什么入口需要联网：日榜是这项功能的核心（DoD 要求断网置灰），本地成绩可以先打，
 * 但无法与其他玩家比较；与其让玩家打完才发现传不上去，不如入口就说清楚。
 */
public class DailyChallengeFragment extends Fragment {

    /** 与大厅共用服务器地址（高级设置里改过 IP，这里跟着变）。 */
    private static final String PREFS = "lobby";
    private static final String KEY_HOST = "host";

    private FragmentDailyBinding binding;
    private RecordListAdapter adapter;
    private DailyChallengeViewModel viewModel;
    private String dayKey;
    private String playerName;
    private boolean available = true;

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

        // 日期在页面创建时定住：跨 0 点重进页面会拿到新的 dayKey，这一页内不跳变。
        dayKey = DailySeed.todayKey();
        binding.textDay.setText(dayKey);
        // 十六进制便于肉眼比对；十进制种子同时写在旁边，验收时可直接贴给服务端接口。
        long seed = DailySeed.seedFor(dayKey);
        binding.textSeed.setText("0x" + DailySeed.hex(seed));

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
            if (best != null && best > 0) {
                binding.textMyBest.setText(getString(R.string.daily_my_best, best));
            } else {
                binding.textMyBest.setText(R.string.daily_my_best_none);
            }
        });
        viewModel.loading().observe(getViewLifecycleOwner(), loading -> {
            if (Boolean.TRUE.equals(loading)) {
                setAvailable(false, getString(R.string.daily_loading), false);
            } else if (viewModel.error().getValue() == null) {
                setAvailable(true, null, true);
            }
        });
        viewModel.error().observe(getViewLifecycleOwner(), error -> {
            if (error != null) {
                // 不把 OkHttp 的底层英文异常甩给玩家；具体原因在 ViewModel 里已打日志。
                setAvailable(false, getString(R.string.daily_unavailable)
                        + "\n" + getString(R.string.daily_retry), true);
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
        // 回到页面时刷新日榜：挑战回来能看到自己的新成绩，服务端刚挂掉也能立刻置灰。
        // load() 自带 loading 防重入，刚进页面时与 onViewCreated 的那次不会重复请求。
        if (binding != null) {
            viewModel.load();
        }
    }

    /**
     * 统一渲染"可用/不可用"：按钮透明度 + 状态横幅。
     *
     * @param ok      是否允许开始
     * @param message 横幅文案；{@code null} 表示隐藏
     * @param clickable 横幅是否可点重试（加载中不可点）
     */
    private void setAvailable(boolean ok, String message, boolean clickable) {
        available = ok;
        if (binding == null) {
            return;
        }
        binding.btnStart.setAlpha(ok ? 1f : 0.45f);
        if (message == null) {
            binding.textStatus.setVisibility(View.GONE);
        } else {
            binding.textStatus.setText(message);
            binding.textStatus.setVisibility(View.VISIBLE);
            binding.textStatus.setClickable(clickable);
        }
    }

    private void startChallenge() {
        if (!available) {
            Toast.makeText(requireContext(), R.string.daily_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        // 固定普通难度 + 固定种子：这两个是"全员同一关"的前提。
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
