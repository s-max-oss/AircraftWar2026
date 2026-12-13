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
 */
public class LobbyFragment extends Fragment implements BattleClient.Listener {

    private static final String PREFS = "lobby";
    private static final String KEY_NAME = "name";
    private static final String KEY_HOST = "host";
    private static final String KEY_PORT = "port";

    /** 只表示大厅视图的样子；Socket 是否连接、对局是否结束由 BattlePhase 表示。 */
    private enum UiState { HOME, WAITING_HOST }

    private FragmentLobbyBinding binding;
    /** Activity 持有的对战连接；跳游戏页时交接 listener，不重新创建 Socket。 */
    private BattleClient client;
    private int selectedDifficulty = GameFragment.DIFFICULTY_NORMAL;
    /** 返回键据此决定“离开大厅”还是“取消建房等待”。 */
    private UiState uiState = UiState.HOME;
    /** 正在走"加入房间"流程，onRoom 时文案不同。 */
    private boolean joining;
    /** START 只允许导航一次，也用于忽略跳页过程中的断线回调。 */
    private boolean navigating;
    /** 本次连接的临时身份，由大厅生成，服务端用它区分房内两人。 */
    private String playerId = "";
    private OnBackPressedCallback backCallback;

    /** Android 创建大厅视图；binding 只在本次视图生命周期内有效。 */
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLobbyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    /** Android 创建视图后绑定按钮、返回键和初始页面状态；此处尚未连接服务器。 */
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

    /** 从游戏或结算页返回时，丢弃已结束的旧连接，下一次建房重新取得 client。 */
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

    /**
     * “创建房间”按钮入口。把地址、临时身份、昵称和房主难度交给 BattleClient；
     * 客户端连上后才发送 HELLO/CREATE，本方法本身不拼 JSON 或写 Socket。
     */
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

    /** 收到 ROOM 后显示服务端分配的房号与人数；进入 WAITING_HOST 只改变大厅视图。 */
    private void showWaiting(String roomId, int playerCount) {
        uiState = UiState.WAITING_HOST;
        binding.waitGroup.setVisibility(View.VISIBLE);
        binding.textRoomId.setText(roomId);
        binding.textWaitHint.setText(getString(R.string.lobby_waiting_players, playerCount));
        binding.textStatus.setText(R.string.lobby_waiting);
    }

    /** “复制房间号”按钮：只读页面上的房号并放入系统剪贴板，不发网络消息。 */
    private void copyRoomId() {
        CharSequence room = binding.textRoomId.getText();
        ClipboardManager manager = (ClipboardManager)
                requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null && room != null && room.length() > 0) {
            manager.setPrimaryClip(ClipData.newPlainText("room", room));
            Toast.makeText(requireContext(), R.string.lobby_copied, Toast.LENGTH_SHORT).show();
        }
    }

    /** 等待页的取消按钮/系统返回键：结束当前连接，恢复可建房的首页。 */
    private void cancelWaiting() {
        if (client != null) {
            client.leave();
        }
        resetClient();
        showHome();
        binding.textStatus.setText(R.string.lobby_status_idle);
    }

    // ==================== 加入 ====================

    /** “加入房间”按钮：弹窗收集六位房号；这里只验长度，存在性由服务端判断。 */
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

    /** 把指定房号和本次身份交给 BattleClient；收到 ROOM/START 后再由回调更新页面。 */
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

    /** 保存下一次连接使用的 host/端口；保存配置不会立即建立 Socket。 */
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

    /** TCP 已连接，不等于已进入房间；随后还要等服务端的 ROOM/START。 */
    @Override
    public void onConnected() {
        // 连接已建立，等服务端回 ROOM。
    }

    /** 收到房间信息：加入者只显示加入成功；房主显示房号并等待第二人。 */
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

    /**
     * 收到服务端 START 才开局。把服务端确定的难度/种子和本机身份交给游戏页；
     * 这是 BattleClient.Listener 回调，不是 Android Fragment 的无参 onStart()。
     */
    @Override
    public void onStart(int difficulty, long seed) {
        if (navigating || binding == null || !isAdded()) {
            return;
        }
        navigating = true;
        Bundle args = new Bundle();
        args.putString(GameFragment.ARG_PLAYER_NAME, nameOrDefault());
        args.putInt(GameFragment.ARG_DIFFICULTY, difficulty);
        args.putBoolean(GameFragment.ARG_BATTLE, true);
        // 同一种子：双方拿到同一个 Random 序列，打的是同一关（旧服务端不带 seed 时为 0）。
        args.putLong(GameFragment.ARG_BATTLE_SEED, seed);
        args.putString(GameFragment.ARG_PLAYER_ID, client == null ? playerId : client.playerId());
        if (client != null) {
            // 之后的对局事件交给游戏页；Socket 保持不关。
            client.setListener(null);
        }
        NavHostFragment.findNavController(this).navigate(R.id.action_lobby_to_game, args);
    }

    /** 大厅不画实时分数；对局事件由跳转后的 BattleSession 接管。 */
    @Override
    public void onOpponentState(OpponentState state) {
        // 大厅不展示对手分数。
    }

    /** 大厅不处理对手死亡，游戏页会接收 PEER_DEAD。 */
    @Override
    public void onPeerDead(OpponentState state) {
    }

    /** 大厅不处理对手离开，游戏页会等待服务端裁决。 */
    @Override
    public void onPeerLeft() {
    }

    /** 正常对局的 OVER 应由游戏页接收；大厅保留接口实现但不结算。 */
    @Override
    public void onBattleOver(BattleResult result) {
        // 正常路径下此时监听者已交给游戏页。
    }

    /** 建房/入房失败时关闭当前连接、还原首页，并把错误码映射为可读文案。 */
    @Override
    public void onError(String code, String message) {
        resetClient();
        showHome();
        if (binding != null) {
            binding.textStatus.setText(R.string.lobby_status_idle);
        }
        showError(errorText(code, message));
    }

    /** 连接阶段变化只用于更新大厅提示；房间等待状态由 ROOM 回调处理。 */
    @Override
    public void onPhaseChanged(BattlePhase phase) {
        if (phase == BattlePhase.CONNECTING && binding != null) {
            binding.textStatus.setText(R.string.lobby_connecting_server);
        }
    }

    /** 跳游戏页之前断线才在大厅报错；跳转期间不覆盖游戏页的处理。 */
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

    /** 收起房主等待面板，恢复建房/加入的大厅视图。 */
    private void showHome() {
        uiState = UiState.HOME;
        joining = false;
        if (binding != null) {
            binding.waitGroup.setVisibility(View.GONE);
        }
    }

    /** 解除大厅监听并让 Activity 关闭共享 Socket；仅在确实离开/重试时调用。 */
    private void resetClient() {
        if (client != null) {
            client.setListener(null);
        }
        activity().resetBattle();
        client = null;
    }

    /** 大厅返回键/返回菜单按钮：结束连接并回到主菜单。 */
    private void leaveLobby() {
        navigating = false;
        if (client != null) {
            client.leave();
        }
        resetClient();
        NavHostFragment.findNavController(this).popBackStack(R.id.menuFragment, false);
    }

    // ==================== 工具 ====================

    /** 取得持有 BattleClient 的 Activity，避免在 Fragment 内另建一条连接。 */
    private MainActivity activity() {
        return (MainActivity) requireActivity();
    }

    /** 大厅昵称和服务器地址的本地偏好设置；不是服务端数据。 */
    private SharedPreferences prefs() {
        return requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 优先取用户保存的地址，否则取构建配置默认值。 */
    private String serverHost() {
        return prefs().getString(KEY_HOST, NetworkConfig.defaultHost());
    }

    /** 优先取用户保存的对战端口，否则使用默认 8888。 */
    private int serverPort() {
        return prefs().getInt(KEY_PORT, NetworkConfig.defaultBattlePort());
    }

    /** 读取并去掉昵称首尾空格；空输入使用默认昵称。 */
    private String nameOrDefault() {
        String name = binding.inputName.getText() == null
                ? "" : binding.inputName.getText().toString().trim();
        return name.isEmpty() ? getString(R.string.menu_default_player) : name;
    }

    /** 建房或加入前保存昵称，下一次进入大厅时可恢复。 */
    private void saveName(String name) {
        prefs().edit().putString(KEY_NAME, name).apply();
    }

    /** 记录房主选定的难度并刷新三个选择按钮；加入者沿用服务端的房主难度。 */
    private void selectDifficulty(int difficulty) {
        selectedDifficulty = difficulty;
        applySegment(binding.btnSimple, difficulty == GameFragment.DIFFICULTY_SIMPLE);
        applySegment(binding.btnNormal, difficulty == GameFragment.DIFFICULTY_NORMAL);
        applySegment(binding.btnHard, difficulty == GameFragment.DIFFICULTY_HARD);
    }

    /** 只同步一个难度按钮的选中态与外观。 */
    private void applySegment(TextView button, boolean selected) {
        button.setBackgroundResource(selected
                ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        button.setSelected(selected);
    }

    /** 视图还存在时显示错误；异步回调晚于视图销毁时直接忽略。 */
    private void showError(String message) {
        if (binding == null) {
            return;
        }
        binding.textError.setText(message);
        binding.textError.setVisibility(View.VISIBLE);
    }

    /** 新一次建房/加入前收起上一条错误提示。 */
    private void hideError() {
        if (binding != null) {
            binding.textError.setVisibility(View.GONE);
        }
    }

    /** 将服务端房间错误码转成界面文案，未知错误保留服务端消息。 */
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

    /** 高级设置只接受 1–65535 端口；无效输入回退默认值。 */
    private int parsePort(String raw) {
        try {
            int port = Integer.parseInt(raw.trim());
            return port > 0 && port <= 65535 ? port : NetworkConfig.defaultBattlePort();
        } catch (NumberFormatException e) {
            return NetworkConfig.defaultBattlePort();
        }
    }

    /** 只释放大厅视图资源；监听者可能已经交给游戏页，不能在这里关闭连接。 */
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
