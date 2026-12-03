package edu.hitsz.aircraftwar.ui.menu;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.databinding.FragmentMenuBinding;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.game.GameFragment;

/**
 * 主菜单：难度选择 + 音乐开关 + 开始游戏（第二页的数据由 {@link #startGame()} 装进 Bundle）。
 *
 * <p>对应 {@code 实验3.pdf} p3 的①「开发难度选择页面」与③「添加音乐开关」。
 * 难度是**三档**（简单/普通/困难），与桌面版 {@code MainMenuPanel} 的
 * {@code JComboBox} 一一对应；游戏内 1–5 级是随时间提升的难度，不是这里的档位。
 *
 * <p>S3 已接入记录与排行榜入口；两页仍复用同一个 Activity 级 {@code RecordRepository}。
 */
public class MainMenuFragment extends Fragment {

    /** 菜单页 ViewBinding，只在当前视图生命周期内使用。 */
    private FragmentMenuBinding binding;
    /** 当前三段难度选择；默认普通，与无参数进入游戏的兜底一致。 */
    private int selectedDifficulty = GameFragment.DIFFICULTY_NORMAL;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // ViewBinding.inflate 同时创建 XML 视图树和类型安全的控件引用；此时还不绑定点击事件。
        binding = FragmentMenuBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Fragment 生命周期回调和点击监听都运行在主线程，可以直接更新 View。

        // 难度控件用 TextView 实现外观，补成互斥单选语义供 TalkBack 识别。
        ArcadeAccessibility.asSingleChoice(binding.btnSimple);
        ArcadeAccessibility.asSingleChoice(binding.btnNormal);
        ArcadeAccessibility.asSingleChoice(binding.btnHard);
        ArcadeAccessibility.asButton(binding.btnStart);
        ArcadeAccessibility.asButton(binding.btnRanking);
        ArcadeAccessibility.asButton(binding.btnRecords);

        // 图标按钮仍控制同一份持久化设置，音频行为不变。
        updateMusicButton();
        binding.switchMusic.setOnClickListener(v -> {
            // 读取当前持久化值后取反，避免额外维护一个可能失真的页面字段。
            audio().setMusicEnabled(!audio().isMusicEnabled());
            // 写入后立刻重新渲染图标、读屏文案和 selected 状态。
            updateMusicButton();
        });

        // 三个难度入口复用一个状态更新方法，保证视觉和 selected 属性同步。
        binding.btnSimple.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_SIMPLE));
        binding.btnNormal.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_NORMAL));
        binding.btnHard.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_HARD));
        binding.btnStart.setOnClickListener(v -> startGame());
        // 排行榜和记录页只改变 Navigation 目的地，共用 Activity 中的 Repository。
        binding.btnRanking.setOnClickListener(v -> NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_ranking));
        binding.btnRecords.setOnClickListener(v -> NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_record));

        // 首次显示时主动渲染默认难度，而不是依赖 XML 恰好设置正确。
        selectDifficulty(GameFragment.DIFFICULTY_NORMAL);
    }

    private MainActivity activity() {
        // requireActivity 在未附着时会立即报错，避免静默返回 null。
        return (MainActivity) requireActivity();
    }

    private edu.hitsz.aircraftwar.platform.audio.GameAudio audio() {
        // 页面不自行 new 播放器，始终使用宿主 Activity 的单例门面。
        return activity().audio();
    }

    private void updateMusicButton() {
        // SharedPreferences 是真实来源，杀进程重启后仍能还原图标状态。
        boolean enabled = audio().isMusicEnabled();
        // 用两张 drawable 区分开/关，不在代码中操作 Bitmap。
        binding.switchMusic.setImageResource(enabled ? R.drawable.ic_music : R.drawable.ic_music_off);
        // contentDescription 随状态变化，读屏用户能知道点击后的结果。
        binding.switchMusic.setContentDescription(getString(enabled
                ? R.string.menu_music_on : R.string.menu_music_off));
        // selected 同步给状态列表 drawable 和无障碍服务。
        binding.switchMusic.setSelected(enabled);
    }

    /** 选中态同时改变底色和可访问性状态。 */
    private void selectDifficulty(int difficulty) {
        // 先更新将传入 Bundle 的事实值，再刷新所有控件。
        selectedDifficulty = difficulty;
        applySegment(binding.btnSimple, difficulty == GameFragment.DIFFICULTY_SIMPLE);
        applySegment(binding.btnNormal, difficulty == GameFragment.DIFFICULTY_NORMAL);
        applySegment(binding.btnHard, difficulty == GameFragment.DIFFICULTY_HARD);
        // descriptionOf 返回 string 资源 id，setText(int) 在这里正是资源重载。
        binding.textDifficultyDesc.setText(descriptionOf(difficulty));
    }

    private void applySegment(TextView button, boolean selected) {
        // 选中段使用强调背景，未选段恢复普通胶囊背景。
        button.setBackgroundResource(selected ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        // selected 状态独立于背景，供无障碍和状态选择器读取。
        button.setSelected(selected);
    }

    private int descriptionOf(int difficulty) {
        // Java 层只选择资源 id，可见中文仍集中在 strings.xml。
        switch (difficulty) {
            case GameFragment.DIFFICULTY_SIMPLE:
                return R.string.menu_difficulty_desc_simple;
            case GameFragment.DIFFICULTY_HARD:
                return R.string.menu_difficulty_desc_hard;
            default:
                return R.string.menu_difficulty_desc_normal;
        }
    }

    private void startGame() {
        // Editable 先转 String，再 trim 去掉用户误输入的首尾空格。
        String playerName = binding.inputPlayerName.getText().toString().trim();
        if (playerName.isEmpty()) {
            // 空输入替换为课程项目的默认玩家名，避免数据库 name 为空。
            playerName = getString(R.string.menu_default_player);
        }
        // Bundle 只携带页面切换需要的基本类型，系统可保存并在重建时恢复。
        Bundle args = new Bundle();
        // Bundle 会跟随 Navigation 回退栈保存；比 static 字段更能承受页面重建。
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        args.putInt(GameFragment.ARG_DIFFICULTY, selectedDifficulty);
        // 使用 nav_graph 中声明的 action，进入游戏页并把参数附在目的地实例上。
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_game, args);
    }

    @Override
    public void onDestroyView() {
        // Fragment 对象可能仍在回退栈里，但它的 View 已销毁；清 binding 防止持有旧视图树。
        binding = null;
        super.onDestroyView();
    }
}
