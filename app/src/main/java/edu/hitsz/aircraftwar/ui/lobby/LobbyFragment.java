package edu.hitsz.aircraftwar.ui.lobby;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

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
 * 联机大厅（协议 v2）：创建房间 / 加入房间。
 *
 * <p>主界面不再暴露服务器 IP/端口，收进"高级设置"弹窗，默认本机 `127.0.0.1`
 * （模拟器与真机都先 `adb reverse`）。建房时由服务端生成 6 位房间号并回 {@code ROOM}，
 * 房主难度锁定，加入者沿用房主难度。
 *
 * <p>连接对象挂在 {@link MainActivity#battle()} 上：服务端把房间绑定在这条 Socket 上，
 * 跳游戏页时只切换 listener，不重新连接、不关闭 Socket。
 *
 * <p>大厅数据流（前后端第一条链路）：
 * <pre>
 *  创建房间：昵称/难度/高级设置 host ──▶ BattleClient.connectForCreate
 *            ──▶ HELLO → CREATE{difficulty} ──▶ 服务端建房 ──▶ ROOM{roomId,1/2}
 *            ──▶ 本页显示房号 + 等待层（可复制/取消）
 *  加入房间：输入 6 位房号 ──▶ connectForJoin ──▶ HELLO → JOIN{roomId}
 *            ──▶ 服务端校验（不存在/满员回 ERROR）──▶ ROOM{roomId,2/2}
 *  开局：    服务端 START{difficulty,players} ──▶ onStart
 *            ──▶ 把 listener 交给 BattleSession ──▶ 导航到游戏页（Socket 不关）
 * </pre>
 * 失败路径统一走 onError：重置连接、回主界面、红字提示（房号不存在/已满/已结束）。
 */
public class LobbyFragment extends Fragment implements BattleClient.Listener {

    private static final String PREFS = "lobby";
    private static final String KEY_NAME = "name";
    private static final String KEY_HOST = "host";
    private static final String KEY_PORT = "port";

    /** 主界面 / 建房后等待对手。 */
    private enum UiState { HOME, WAITING_HOST }

    private FragmentLobbyBinding binding;
    private BattleClient client;
    private int selectedDifficulty = GameFragment.DIFFICULTY_NORMAL;
    private UiState uiState = UiState.HOME;
    /** 正在走"加入房间"流程，onRoom 时文案不同。 */
    private boolean joining;
    private boolean navigating;
    private String playerId = "";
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
        ArcadeAccessibility.asButton(binding.btnCreate);
        ArcadeAccessibility.asButton(binding.btnJoin);
        ArcadeAccessibility.asButton(binding.btnAdvanced);
        ArcadeAccessibility.asButton(binding.btnBackMenu);
        ArcadeAccessibility.asButton(binding.btnCopy);
        ArcadeAccessibility.asButton(binding.btnCancel);
        ArcadeAccessibility.asSingleChoice(binding.btnSimple);
        ArcadeAccessibility.asSingleChoice(binding.btnNormal);
        ArcadeAccessibility.asSingleChoice(binding.btnHard);

        binding.inputName.setText(prefs().getString(KEY_NAME, ""));
        binding.textStatus.setText(R.string.lobby_status_idle);

        binding.btnSimple.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_SIMPLE));
        binding.btnNormal.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_NORMAL));
        binding.btnHard.setOnClickListener(v -> selectDifficulty(GameFragment.DIFFICULTY_HARD));
        binding.btnCreate.setOnClickListener(v -> createRoom());
        binding.btnJoin.setOnClickListener(v -> showJoinDialog());
        binding.btnAdvanced.setOnClickListener(v -> showAdvancedDialog());
        binding.btnCopy.setOnClickListener(v -> copyRoomId());
        binding.btnCancel.setOnClickListener(v -> cancelWaiting());
        binding.btnBack.setOnClickListener(v -> leaveLobby());
        binding.btnBackMenu.setOnClickListener(v -> leaveLobby());

        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (uiState == UiState.WAITING_HOST) {
                    cancelWaiting();
                } else {
                    leaveLobby();
                }
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), backCallback);

        selectDifficulty(GameFragment.DIFFICULTY_NORMAL);
        showHome();
    }

    @Override
    public void onResume() {
        super.onResume();
        // 从结算页 pop 回大厅：上一局连接已完成，清掉重新开始。
        if (client != null && (client.isClosed()
                || client.phase() == BattlePhase.OVER
                || client.phase() == BattlePhase.DISCONNECTED)) {
            resetClient();
            showHome();
        }
    }

    // ==================== 建房 ====================

    private void createRoom() {
        if (client != null && !client.isClosed()) {
            return;
        }
        navigating = false;
        joining = false;
        hideError();
        binding.textStatus.setText(R.string.lobby_creating);

        String name = nameOrDefault();
        saveName(name);
        playerId = "p-" + UUID.randomUUID().toString().substring(0, 8);
        client = activity().battle();
        client.setListener(this);
        client.connectForCreate(serverHost(), serverPort(), playerId, name, selectedDifficulty);
    }

    private void showWaiting(String roomId, int playerCount) {
        uiState = UiState.WAITING_HOST;
        binding.waitGroup.setVisibility(View.VISIBLE);
        binding.textRoomId.setText(roomId);
        binding.textWaitHint.setText(getString(R.string.lobby_waiting_players, playerCount));
        binding.textStatus.setText(R.string.lobby_waiting);
    }

    private void copyRoomId() {
        CharSequence room = binding.textRoomId.getText();
        ClipboardManager manager = (ClipboardManager)
                requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null && room != null && room.length() > 0) {
            manager.setPrimaryClip(ClipData.newPlainText("room", room));
            Toast.makeText(requireContext(), R.string.lobby_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelWaiting() {
        if (client != null) {
            client.leave();
        }
        resetClient();
        showHome();
        binding.textStatus.setText(R.string.lobby_status_idle);
    }

    // ==================== 加入 ====================

    private void showJoinDialog() {
        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_join, null);
        EditText input = dialogView.findViewById(R.id.inputRoomId);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.lobby_join_title)
                .setView(dialogView)
                .setPositiveButton(R.string.lobby_join_ok, (dialog, which) -> {
                    String roomId = input.getText() == null
                            ? "" : input.getText().toString().trim();
                    if (roomId.length() != 6) {
                        showError(getString(R.string.lobby_room_required));
                        return;
                    }
                    joinRoom(roomId);
                })
                .setNegativeButton(R.string.lobby_cancel, null)
                .show();
    }

    private void joinRoom(String roomId) {
        if (client != null && !client.isClosed()) {
            return;
        }
        navigating = false;
        joining = true;
        hideError();
        binding.textStatus.setText(R.string.lobby_joining);

        String name = nameOrDefault();
        saveName(name);
        playerId = "p-" + UUID.randomUUID().toString().substring(0, 8);
        client = activity().battle();
        client.setListener(this);
        client.connectForJoin(serverHost(), serverPort(), playerId, name, roomId);
    }

    // ==================== 高级设置 ====================

    private void showAdvancedDialog() {
        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_advanced, null);
        EditText hostInput = dialogView.findViewById(R.id.inputHost);
        EditText portInput = dialogView.findViewById(R.id.inputPort);
        hostInput.setText(serverHost());
        portInput.setText(String.valueOf(serverPort()));

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.lobby_advanced_title)
                .setView(dialogView)
                .setPositiveButton(R.string.lobby_save, (dialog, which) -> {
                    String host = hostInput.getText() == null
                            ? "" : hostInput.getText().toString().trim();
                    if (host.isEmpty()) {
                        host = NetworkConfig.defaultHost();
                    }
                    int port = parsePort(portInput.getText() == null
                            ? "" : portInput.getText().toString());
                    prefs().edit().putString(KEY_HOST, host).putInt(KEY_PORT, port).apply();
                    Toast.makeText(requireContext(), getString(R.string.lobby_saved_settings,
                            host, port), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.lobby_cancel, null)
                .show();
    }

    // ==================== BattleClient.Listener ====================

    @Override
    public void onConnected() {
        // 连接已建立，等服务端回 ROOM。
    }

    @Override
    public void onRoom(String roomId, String status, int playerCount) {
        if (roomId == null || roomId.isEmpty()) {
            return;
        }
        if (joining) {
            binding.textStatus.setText(getString(R.string.lobby_joined, roomId));
            return;
        }
        if (uiState != UiState.WAITING_HOST) {
            showWaiting(roomId, playerCount);
        } else {
            binding.textWaitHint.setText(getString(R.string.lobby_waiting_players, playerCount));
        }
    }

    @Override
    public void onStart(int difficulty) {
        if (navigating || binding == null || !isAdded()) {
            return;
        }
        navigating = true;
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, nameOrDefault());
        args.putInt(GameFragment.ARG_DIFFICULTY, difficulty);
        args.putBoolean(GameFragment.ARG_BATTLE, true);
        args.putString(GameFragment.ARG_PLAYER_ID, client == null ? playerId : client.playerId());
        if (client != null) {
            // 之后的对局事件交给游戏页；Socket 保持不关。
            client.setListener(null);
        }
        NavHostFragment.findNavController(this).navigate(R.id.action_lobby_to_game, args);
    }

    @Override
    public void onOpponentState(OpponentState state) {
        // 大厅不展示对手分数。
    }

    @Override
    public void onPeerDead(OpponentState state) {
    }

    @Override
    public void onPeerLeft() {
    }

    @Override
    public void onBattleOver(BattleResult result) {
        // 正常路径下此时监听者已交给游戏页。
    }

    @Override
    public void onError(String code, String message) {
        resetClient();
        showHome();
        if (binding != null) {
            binding.textStatus.setText(R.string.lobby_status_idle);
        }
        showError(errorText(code, message));
    }

    @Override
    public void onPhaseChanged(BattlePhase phase) {
        if (phase == BattlePhase.CONNECTING && binding != null) {
            binding.textStatus.setText(R.string.lobby_connecting_server);
        }
    }

    @Override
    public void onClosed() {
        if (navigating) {
            return;
        }
        resetClient();
        showHome();
        showError(getString(R.string.game_disconnected));
    }

    // ==================== 页面状态 ====================

    private void showHome() {
        uiState = UiState.HOME;
        joining = false;
        if (binding != null) {
            binding.waitGroup.setVisibility(View.GONE);
        }
    }

    private void resetClient() {
        if (client != null) {
            client.setListener(null);
        }
        activity().resetBattle();
        client = null;
    }

    private void leaveLobby() {
        navigating = false;
        if (client != null) {
            client.leave();
        }
        resetClient();
        NavHostFragment.findNavController(this).popBackStack(R.id.menuFragment, false);
    }

    // ==================== 工具 ====================

    private MainActivity activity() {
        return (MainActivity) requireActivity();
    }

    private SharedPreferences prefs() {
        return requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private String serverHost() {
        return prefs().getString(KEY_HOST, NetworkConfig.defaultHost());
    }

    private int serverPort() {
        return prefs().getInt(KEY_PORT, NetworkConfig.defaultBattlePort());
    }

    private String nameOrDefault() {
        String name = binding.inputName.getText() == null
                ? "" : binding.inputName.getText().toString().trim();
        return name.isEmpty() ? getString(R.string.menu_default_player) : name;
    }

    private void saveName(String name) {
        prefs().edit().putString(KEY_NAME, name).apply();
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

    private void showError(String message) {
        if (binding == null) {
            return;
        }
        binding.textError.setText(message);
        binding.textError.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        if (binding != null) {
            binding.textError.setVisibility(View.GONE);
        }
    }

    private String errorText(String code, String message) {
        if ("ROOM_NOT_FOUND".equals(code)) {
            return getString(R.string.lobby_room_not_found);
        }
        if ("ROOM_FULL".equals(code)) {
            return getString(R.string.lobby_room_full);
        }
        if ("ROOM_FINISHED".equals(code)) {
            return getString(R.string.lobby_room_closed);
        }
        return message == null || message.isEmpty()
                ? getString(R.string.game_disconnected) : message;
    }

    private int parsePort(String raw) {
        try {
            int port = Integer.parseInt(raw.trim());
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
        binding = null;
        super.onDestroyView();
    }
}
