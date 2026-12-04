package edu.hitsz.aircraftwar.ui.lobby;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import java.util.Random;
import java.util.UUID;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.battle.BattlePhase;
import edu.hitsz.aircraftwar.core.battle.BattleResult;
import edu.hitsz.aircraftwar.core.battle.OpponentState;
import edu.hitsz.aircraftwar.databinding.FragmentLobbyBinding;
import edu.hitsz.aircraftwar.network.BattleClient;
import edu.hitsz.aircraftwar.network.NetworkConfig;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.game.GameFragment;

/**
 * 联机大厅：填写昵称/服务器/房间号，连上后等服务端凑齐两人。
 *
 * <p>连接对象挂在 {@link MainActivity#battle()} 上而不是本页：服务端把"房间"绑定在
 * 这条 Socket 上，跳游戏页时如果断开重连就会丢房间，所以大厅只负责建立连接，
 * 跳转前把 listener 交给游戏页，Socket 本身不关。
 *
 * <p>房间号留空 = 快速匹配；服务端分配房间后会回一条 {@code ROOM}，这里把号回填。
 */
public class LobbyFragment extends Fragment implements BattleClient.Listener {

    private static final String PREFS = "lobby";
    private static final String KEY_NAME = "name";
    private static final String KEY_HOST = "host";

    private FragmentLobbyBinding binding;
    private BattleClient client;
    private int selectedDifficulty = GameFragment.DIFFICULTY_NORMAL;
    private boolean navigating;
    private OnBackPressedCallback backCallback;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLobbyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ArcadeAccessibility.asButton(binding.btnBack);
        ArcadeAccessibility.asButton(binding.btnConnect);
        ArcadeAccessibility.asButton(binding.btnBackMenu);
        ArcadeAccessibility.asSingleChoice(binding.btnSimple);
        ArcadeAccessibility.asSingleChoice(binding.btnNormal);
        ArcadeAccessibility.asSingleChoice(binding.btnHard);

        SharedPreferences prefs = prefs();
        binding.inputName.setText(prefs.getString(KEY_NAME, ""));
        binding.inputHost.setText(NetworkConfig.defaultHost());
        binding.inputPort.setText(String.valueOf(NetworkConfig.defaultBattlePort()));

        binding.btnSimple.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_SIMPLE));
        binding.btnNormal.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_NORMAL));
        binding.btnHard.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_HARD));
        binding.btnRandomRoom.setOnClickListener(v ->
                binding.inputRoom.setText(String.format(java.util.Locale.US, "%06d",
                        new Random().nextInt(1_000_000))));
        binding.btnConnect.setOnClickListener(v -> connect());
        binding.btnBack.setOnClickListener(v -> leaveLobby());
        binding.btnBackMenu.setOnClickListener(v -> leaveLobby());

        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                leaveLobby();
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), backCallback);

        selectDifficulty(GameFragment.DIFFICULTY_NORMAL);
        updateStatus(R.string.lobby_status_idle);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 从结算页 pop 回大厅：上一局的连接已完成，清掉它重新开始。
        if (client != null && (client.isClosed()
                || client.phase() == BattlePhase.OVER
                || client.phase() == BattlePhase.DISCONNECTED)) {
            resetClient();
        }
    }

    // ==================== 连接 ====================

    private void connect() {
        if (client != null && !client.isClosed()) {
            // 已经连着：相当于"重试/取消排队"前的防抖，不重复建连。
            return;
        }
        navigating = false;
        binding.textError.setVisibility(View.GONE);
        updateStatus(R.string.lobby_status_connecting);

        String name = text(binding.inputName);
        if (name.isEmpty()) {
            name = getString(R.string.menu_default_player);
        }
        prefs().edit().putString(KEY_NAME, name).apply();

        String host = text(binding.inputHost);
        if (host.isEmpty()) {
            host = NetworkConfig.defaultHost();
        }
        // 云榜（结算上传/排行榜页）也跟随这个 IP，避免两处各填一次。
        prefs().edit().putString(KEY_HOST, host).apply();
        int port = parsePort(text(binding.inputPort));
        String roomId = text(binding.inputRoom);
        String playerId = "p-" + UUID.randomUUID().toString().substring(0, 8);

        client = activity().battle();
        client.setListener(this);
        client.connect(host, port, playerId, name, roomId, selectedDifficulty);
    }

    private void resetClient() {
        if (client != null) {
            client.setListener(null);
        }
        activity().resetBattle();
        client = null;
        updateStatus(R.string.lobby_status_idle);
    }

    private void leaveLobby() {
        navigating = false;
        if (client != null) {
            client.setListener(null);
        }
        activity().resetBattle();
        client = null;
        NavHostFragment.findNavController(this).popBackStack(R.id.menuFragment, false);
    }

    // ==================== BattleClient.Listener ====================

    @Override
    public void onConnected() {
        updateStatus(R.string.lobby_status_connected);
    }

    @Override
    public void onRoom(String roomId, String status, int playerCount) {
        if ("MATCHING".equals(status)) {
            updateStatus(R.string.lobby_status_matching);
            return;
        }
        if (roomId != null && !roomId.isEmpty()) {
            binding.inputRoom.setText(roomId);
        }
        binding.textStatus.setText(getString(R.string.lobby_status_room, roomId, playerCount));
    }

    @Override
    public void onOpponentState(OpponentState state) {
        // 大厅不展示对手分数，游戏页会接管。
    }

    @Override
    public void onPeerDead(OpponentState state) {
    }

    @Override
    public void onPeerLeft() {
    }

    @Override
    public void onBattleOver(BattleResult result) {
        // 正常路径下此时监听者已交给游戏页；这里兜底不做事。
    }

    @Override
    public void onError(String code, String message) {
        showError(code + ": " + message);
    }

    @Override
    public void onPhaseChanged(BattlePhase phase) {
        switch (phase) {
            case CONNECTING:
                updateStatus(R.string.lobby_status_connecting);
                break;
            case WAITING:
                updateStatus(R.string.lobby_status_connected);
                break;
            case RUNNING:
                updateStatus(R.string.lobby_status_playing);
                break;
            default:
                break;
        }
    }

    @Override
    public void onStart(int difficulty) {
        if (navigating || binding == null || !isAdded()) {
            return;
        }
        navigating = true;
        String playerName = text(binding.inputName);
        if (playerName.isEmpty()) {
            playerName = getString(R.string.menu_default_player);
        }
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, playerName);
        args.putInt(GameFragment.ARG_DIFFICULTY, difficulty);
        args.putBoolean(GameFragment.ARG_BATTLE, true);
        args.putString(GameFragment.ARG_PLAYER_ID,
                client == null ? "" : client.playerId());
        if (client != null) {
            // 之后的对局事件都交给游戏页；Socket 保持不关。
            client.setListener(null);
        }
        NavHostFragment.findNavController(this).navigate(R.id.action_lobby_to_game, args);
    }

    @Override
    public void onClosed() {
        if (navigating) {
            return;
        }
        resetClient();
        showError(getString(R.string.game_disconnected));
    }

    // ==================== 工具 ====================

    private MainActivity activity() {
        return (MainActivity) requireActivity();
    }

    private SharedPreferences prefs() {
        return requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void selectDifficulty(int difficulty) {
        selectedDifficulty = difficulty;
        applySegment(binding.btnSimple, difficulty == GameFragment.DIFFICULTY_SIMPLE);
        applySegment(binding.btnNormal, difficulty == GameFragment.DIFFICULTY_NORMAL);
        applySegment(binding.btnHard, difficulty == GameFragment.DIFFICULTY_HARD);
    }

    private void applySegment(TextView button, boolean selected) {
        button.setBackgroundResource(selected
                ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        button.setSelected(selected);
    }

    private void updateStatus(int stringRes) {
        binding.textStatus.setText(stringRes);
    }

    private void showError(String message) {
        binding.textError.setText(message);
        binding.textError.setVisibility(View.VISIBLE);
    }

    private static String text(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }

    private int parsePort(String raw) {
        try {
            int port = Integer.parseInt(raw);
            return port > 0 && port <= 65535 ? port : NetworkConfig.defaultBattlePort();
        } catch (NumberFormatException e) {
            return NetworkConfig.defaultBattlePort();
        }
    }

    @Override
    public void onDestroyView() {
        if (backCallback != null) {
            backCallback.remove();
            backCallback = null;
        }
        // 注意：不在这里清 listener。跳转游戏页时大厅视图也会销毁，但连接已经交给
        // 游戏页，这里再 setListener(null) 会把游戏页的监听者覆盖掉（S4 联调踩过）。
        // 离开大厅（返回主菜单）由 leaveLobby() 统一 reset，不依赖视图销毁时机。
        binding = null;
        super.onDestroyView();
    }
}
