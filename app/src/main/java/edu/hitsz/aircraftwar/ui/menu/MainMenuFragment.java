package edu.hitsz.aircraftwar.ui.menu;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.databinding.FragmentMenuBinding;
import edu.hitsz.aircraftwar.network.NetworkConfig;
import edu.hitsz.aircraftwar.network.RankingApi;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.daily.DailyRankSync;
import edu.hitsz.aircraftwar.ui.game.GameFragment;

/**
 * 主菜单：难度选择 + 音乐开关 + 开始游戏（第二页的数据由 {@link #startGame()} 装进 Bundle）。
 *
 * <p>对应 {@code 实验3.pdf} p3 的①「开发难度选择页面」与③「添加音乐开关」。
 * 难度是**三档**（简单/普通/困难），与桌面版 {@code MainMenuPanel} 的
 * {@code JComboBox} 一一对应；游戏内 1–5 级是随时间提升的难度，不是这里的档位。
 *
 * <p>记录与排行榜在功能接入前不展示入口，避免把开发阶段标记暴露给玩家。
 */
public class MainMenuFragment extends Fragment {

    /** 与大厅共用一份服务器地址：高级设置里改过 IP，每日挑战探活也跟着变。 */
    private static final String PREFS = "lobby";
    private static final String KEY_HOST = "host";
    /** S5 增强：记住上次的难度与昵称，下次启动直接恢复。 */
    private static final String MENU_PREFS = "menu";
    private static final String KEY_DIFFICULTY = "difficulty";
    private static final String KEY_PLAYER_NAME = "playerName";

    private FragmentMenuBinding binding;
    private int selectedDifficulty = GameFragment.DIFFICULTY_NORMAL;
    /**
     * S5 迭代 2：探活只决定<strong>联机对战</strong>入口是否可用。
     *
     * <p>每日挑战断网也能打（种子与修正本地可算，成绩先存本地、联网后自动补传），
     * 所以它不再受探活结果影响。
     */
    private boolean onlineAvailable = true;
    private boolean onlineCheckInFlight;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentMenuBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ArcadeAccessibility.asSingleChoice(binding.btnSimple);
        ArcadeAccessibility.asSingleChoice(binding.btnNormal);
        ArcadeAccessibility.asSingleChoice(binding.btnHard);
        ArcadeAccessibility.asButton(binding.btnStart);
        ArcadeAccessibility.asButton(binding.btnRanking);
        ArcadeAccessibility.asButton(binding.btnRecords);
        ArcadeAccessibility.asButton(binding.btnBattle);
        ArcadeAccessibility.asButton(binding.btnDaily);

        // 图标按钮仍控制同一份持久化设置，音频行为不变。
        updateMusicButton();
        binding.switchMusic.setOnClickListener(v -> {
            audio().setMusicEnabled(!audio().isMusicEnabled());
            updateMusicButton();
        });

        binding.btnSimple.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_SIMPLE));
        binding.btnNormal.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_NORMAL));
        binding.btnHard.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_HARD));
        binding.btnStart.setOnClickListener(v -> startGame());
        binding.btnRanking.setOnClickListener(v -> NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_ranking));
        binding.btnRecords.setOnClickListener(v -> NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_record));
        binding.btnBattle.setOnClickListener(v -> {
            if (onlineAvailable) {
                NavHostFragment.findNavController(this).navigate(R.id.action_menu_to_lobby);
            } else {
                Toast.makeText(requireContext(), R.string.menu_battle_online,
                        Toast.LENGTH_SHORT).show();
            }
        });
        binding.btnDaily.setOnClickListener(v -> {
            // 每日挑战离线可玩：不检查联网状态，进页面后由页面自己提示"离线/联网补传"。
            Bundle args = new Bundle();
            args.putString(GameFragment.ARG_PLAYER_NAME, currentPlayerName());
            NavHostFragment.findNavController(this)
                    .navigate(R.id.action_menu_to_daily, args);
        });

        // S5 增强：恢复上次的昵称与难度（与音乐开关一样属于本地偏好）。
        SharedPreferences menuPrefs = requireContext()
                .getSharedPreferences(MENU_PREFS, Context.MODE_PRIVATE);
        String savedName = menuPrefs.getString(KEY_PLAYER_NAME, "");
        if (savedName != null && !savedName.isEmpty()) {
            binding.inputPlayerName.setText(savedName);
        }
        selectDifficulty(menuPrefs.getInt(KEY_DIFFICULTY, GameFragment.DIFFICULTY_NORMAL));
    }

    @Override
    public void onPause() {
        super.onPause();
        // 离开主菜单时记住昵称；难度在 selectDifficulty 里即时保存。
        if (binding != null) {
            requireContext().getSharedPreferences(MENU_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PLAYER_NAME,
                            binding.inputPlayerName.getText().toString().trim())
                    .apply();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // 每次回主菜单重新探活：服务端可能刚启动/刚关掉，不能只在启动时判断一次。
        checkOnlineAvailability();
        // 联网后顺手补传断网期间打的每日挑战成绩（每日挑战页也会触发，有防重入）。
        syncDailyRanks();
    }

    /** S5：主菜单触发一次日榜补传，让"联网后自动上榜"不必等到玩家再进每日挑战页。 */
    private void syncDailyRanks() {
        String host = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, NetworkConfig.defaultHost());
        DailyRankSync.sync(activity().records(),
                new RankingApi(NetworkConfig.rankingBaseUrl(host)));
    }

    /**
     * GET {@code /health} 决定两个网络入口是否可用（联机对战 8888 / 每日挑战日榜 8080
     * 由同一个服务端进程同时提供）。
     *
     * <p>异步执行、不阻塞主线程；失败时按钮降透明度 + 底下显示原因，成功自动恢复。
     * 若 8080 通但 8888 异常（极少见），大厅页自己的连接失败提示仍会兜底。
     */
    private void checkOnlineAvailability() {
        if (binding == null || onlineCheckInFlight) {
            return;
        }
        onlineCheckInFlight = true;
        String host = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, NetworkConfig.defaultHost());
        new RankingApi(NetworkConfig.rankingBaseUrl(host))
                .ping(new RankingApi.ResultCallback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean result) {
                        onlineCheckInFlight = false;
                        applyOnlineAvailability(true);
                    }

                    @Override
                    public void onFailure(String message) {
                        onlineCheckInFlight = false;
                        applyOnlineAvailability(false);
                    }
                });
    }

    private void applyOnlineAvailability(boolean available) {
        onlineAvailable = available;
        if (binding == null) {
            return;
        }
        // 只有联机对战依赖服务器；每日挑战保持可用。
        binding.btnBattle.setAlpha(available ? 1f : 0.45f);
        binding.btnDaily.setAlpha(1f);
        binding.textOnlineHint.setVisibility(available ? View.GONE : View.VISIBLE);
    }

    private MainActivity activity() {
        return (MainActivity) requireActivity();
    }

    private edu.hitsz.aircraftwar.platform.audio.GameAudio audio() {
        return activity().audio();
    }

    private void updateMusicButton() {
        boolean enabled = audio().isMusicEnabled();
        binding.switchMusic.setImageResource(enabled ? R.drawable.ic_music : R.drawable.ic_music_off);
        binding.switchMusic.setContentDescription(getString(enabled
                ? R.string.menu_music_on : R.string.menu_music_off));
        binding.switchMusic.setSelected(enabled);
    }

    /** 选中态同时改变底色和可访问性状态，并记住本次选择。 */
    private void selectDifficulty(int difficulty) {
        selectedDifficulty = difficulty;
        applySegment(binding.btnSimple, difficulty == GameFragment.DIFFICULTY_SIMPLE);
        applySegment(binding.btnNormal, difficulty == GameFragment.DIFFICULTY_NORMAL);
        applySegment(binding.btnHard, difficulty == GameFragment.DIFFICULTY_HARD);
        binding.textDifficultyDesc.setText(descriptionOf(difficulty));
        requireContext().getSharedPreferences(MENU_PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_DIFFICULTY, difficulty).apply();
    }

    private void applySegment(TextView button, boolean selected) {
        button.setBackgroundResource(selected ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        button.setSelected(selected);
    }

    private int descriptionOf(int difficulty) {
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
        String playerName = currentPlayerName();
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        args.putInt(GameFragment.ARG_DIFFICULTY, selectedDifficulty);
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_menu_to_game, args);
    }

    /** 昵称留空时用默认值：三个入口（单机/每日挑战/结算再来一局）口径一致。 */
    private String currentPlayerName() {
        String playerName = binding.inputPlayerName.getText().toString().trim();
        return playerName.isEmpty() ? getString(R.string.menu_default_player) : playerName;
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
