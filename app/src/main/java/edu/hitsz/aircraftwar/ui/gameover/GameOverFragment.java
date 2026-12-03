package edu.hitsz.aircraftwar.ui.gameover;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.databinding.FragmentGameoverBinding;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.DifficultyLabels;
import edu.hitsz.aircraftwar.ui.common.SimpleViewModelFactory;
import edu.hitsz.aircraftwar.ui.game.GameFragment;

/**
 * 结算页：只负责把 {@code Bundle} 里的数字摆到界面上，不做任何计算。
 *
 * <p>数据全部来自 {@link GameFragment} 跳转时带的参数——包括难度档位，
 * 这样"再来一局"能原样带着同一难度回去，不需要在页面之间共享状态。
 *
 * <p>返回键与"返回主菜单"走同一条路：{@code popBackStack(menuFragment)}，
 * 保证结算页不会留在回退栈里（否则按返回会回到已经结束的那一局）。
 */
public class GameOverFragment extends Fragment {

    /** 结算页视图引用，仅在视图生命周期内有效。 */
    private FragmentGameoverBinding binding;
    /** 保存重开所需昵称，不必回头读取已经销毁的游戏页。 */
    private String playerName;
    /** 保存重开所需开局难度。 */
    private int difficulty;
    /** 自定义系统返回键行为，并随视图销毁移除。 */
    private OnBackPressedCallback backCallback;
    /** 持有异步保存结果，配置变化时继续复用。 */
    private GameOverViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // inflate 只创建结算页视图；数据库任务要等 onViewCreated 取得导航参数后再组装。
        binding = FragmentGameoverBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // 街机风 TextView 手动补充 Button 语义，保证 TalkBack 可识别。
        ArcadeAccessibility.asButton(binding.btnRestart);
        ArcadeAccessibility.asButton(binding.btnBackMenu);

        // 所有字段都提供默认值，避免进程重建或错误入口导致结算页崩溃。
        Bundle args = getArguments();
        // 基本类型直接从导航快照读取，不再访问已经停止的 GameLogic。
        int score = args == null ? 0 : args.getInt(GameFragment.GameOverArgs.SCORE, 0);
        int kills = args == null ? 0 : args.getInt(GameFragment.GameOverArgs.KILLS, 0);
        int durationSec = args == null ? 0 : args.getInt(GameFragment.GameOverArgs.DURATION_SEC, 0);
        difficulty = args == null ? GameFragment.DIFFICULTY_NORMAL
                : args.getInt(GameFragment.GameOverArgs.DIFFICULTY, GameFragment.DIFFICULTY_NORMAL);
        playerName = args == null ? getString(R.string.menu_default_player)
                : args.getString(GameFragment.GameOverArgs.PLAYER_NAME, getString(R.string.menu_default_player));
        if (playerName == null || playerName.isEmpty()) {
            playerName = getString(R.string.menu_default_player);
        }

        // 数字转 String 可避免 TextView.setText(int) 把分数误当成资源 id。
        binding.textScore.setText(String.valueOf(score));
        // 带占位符的可见文案统一由 strings.xml 格式化，便于维护和国际化。
        binding.textPlayer.setText(getString(R.string.gameover_player, playerName));
        binding.textKills.setText(getString(R.string.gameover_kills_value, kills));
        binding.textDuration.setText(getString(R.string.gameover_duration_value,
                durationSec / 60, durationSec % 60));
        binding.textDifficulty.setText(DifficultyLabels.of(requireContext(), difficulty));

        // 数据库存终局等级和开局难度两个概念，排行榜筛选只用后者。
        int finalLevel = args == null ? difficulty
                : args.getInt(GameFragment.GameOverArgs.FINAL_LEVEL, difficulty);
        long gameTimeMs = args == null ? durationSec * 1000L
                : args.getLong(GameFragment.GameOverArgs.GAME_TIME_MS, durationSec * 1000L);
        long recordTime = args == null ? 0L
                : args.getLong(GameFragment.GameOverArgs.RECORD_TIME, 0L);
        if (recordTime <= 0L) {
            // 兼容旧导航参数：没有死亡时刻时退化为当前时间，保证 recordTime 可排序。
            recordTime = System.currentTimeMillis();
        }
        // 页面只负责把 Bundle 参数拼成纯数据对象；查旧最佳、插入都在 ViewModel 的
        // Executor 里做，主线程不碰数据库（AGENTS §8 线程约定）。
        // id 先传 0；SQLite 插入后会用自增主键覆盖。
        GameRecord record = new GameRecord(0, playerName, score, kills, gameTimeMs,
                recordTime, finalLevel, difficulty);
        // Repository 由 Activity 统一持有，结算页无需知道底层是 SQLite 还是文件。
        RecordRepository repository = ((MainActivity) requireActivity()).records();
        // 以当前 Fragment 为 owner：配置变化重建页面时，FragmentManager 会保留对应 ViewModelStore。
        viewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new GameOverViewModel(repository, record)))
                .get(GameOverViewModel.class);
        // LiveData 只在该结算页可见时回调；旋转后 ViewModel 还在，不会重复入库。
        // 使用 viewLifecycleOwner，而不是 Fragment 本身，保证旧视图销毁后观察者自动解绑。
        viewModel.bestResult().observe(getViewLifecycleOwner(), result -> {
            if (result == null) {
                // LiveData 尚未产生后台结果时不刷新占位 UI。
                return;
            }
            // 观察者运行在主线程，可以直接更新 TextView。
            binding.textBest.setText(getString(R.string.gameover_best, result.bestScore));
            binding.textNewRecord.setVisibility(result.newRecord ? View.VISIBLE : View.GONE);
        });

        // 点击监听只分发到导航方法，避免在 lambda 中堆积回退栈细节。
        binding.btnRestart.setOnClickListener(v -> restart());
        binding.btnBackMenu.setOnClickListener(v -> backToMenu());

        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                backToMenu();
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                // 绑定 viewLifecycleOwner，旧视图销毁时回调自动失效。
                .addCallback(getViewLifecycleOwner(), backCallback);
    }

    /** 再来一局：先把这一局（game + gameover）从回退栈清掉，再用同一难度重进游戏页。 */
    private void restart() {
        // 当前 Fragment 所属 NavHost 的控制器负责修改回退栈。
        NavController navController = NavHostFragment.findNavController(this);
        // inclusive=true 连 gameFragment 本身一起弹出，避免新一局结束后返回到上一局。
        navController.popBackStack(R.id.gameFragment, true);

        // 新一局只需要昵称与开局难度，不携带上一局的分数、时长等结果。
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        args.putInt(GameFragment.ARG_DIFFICULTY, difficulty);
        navController.navigate(R.id.action_menu_to_game, args);
    }

    private void backToMenu() {
        // false 保留菜单目的地本身，只移除其上的游戏与结算页。
        NavHostFragment.findNavController(this).popBackStack(R.id.menuFragment, false);
    }

    @Override
    public void onDestroyView() {
        if (backCallback != null) {
            // 显式移除并清引用，避免旧页面继续接收返回事件。
            backCallback.remove();
            backCallback = null;
        }
        // Fragment 对象可能仍在，但旧 View 树必须允许被回收。
        binding = null;
        super.onDestroyView();
    }
}
