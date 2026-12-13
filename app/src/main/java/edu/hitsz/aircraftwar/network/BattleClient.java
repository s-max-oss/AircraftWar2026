package edu.hitsz.aircraftwar.network;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import edu.hitsz.aircraftwar.core.battle.BattlePhase;
import edu.hitsz.aircraftwar.core.battle.BattleProtocol;
import edu.hitsz.aircraftwar.core.battle.BattleStateMachine;

/**
 * 对战客户端：一条 Socket 长连接 + 一个发送线程 + 主线程回调。
 *
 * <p>线程模型（实验5_V3 p13 的三条硬约束）：
 * <ul>
 *   <li>连接与读循环在后台线程，绝不在主线程联网；</li>
 *   <li>所有回调经 {@link Handler} 投递回主线程，页面可以直接改 View；</li>
 *   <li>发送走单线程队列，避免主线程写 Socket 时被网络阻塞。</li>
 * </ul>
 *
 * <p>分帧：服务端一行一 JSON，{@code readLine()} 按换行切；发送用 {@code println} 补换行。
 */
public final class BattleClient {

    private static final String TAG = "BattleClient";

    /** 大厅/游戏页实现此接口；ROOM 属于房间消息，其余对局事件由状态机转交。 */
    public interface Listener extends BattleStateMachine.Listener {
        void onConnected();

        void onRoom(String roomId, String status, int playerCount);

        void onClosed();
    }

    /** 读线程只负责收字节；解析后的消息和页面回调都回到 Android 主线程。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService sender = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "battle-sender");
        thread.setDaemon(true);
        return thread;
    });
    private final BattleStateMachine stateMachine;
    /** 连接可发送/继续心跳时为 true；close 或读循环退出时变为 false。 */
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Runnable pingTask = this::sendPing;

    private volatile Listener listener;
    private volatile Socket socket;
    private volatile PrintWriter output;
    private String playerId = "";
    private String name = "";

    /** 连接成功后要做的第一件事：建房还是加入。 */
    private enum PendingAction { NONE, CREATE, JOIN }

    private PendingAction pendingAction = PendingAction.NONE;
    private int pendingDifficulty = 2;
    private String pendingRoomId = "";

    /** 由 Activity 为一次联机流程创建；初始 listener 通常是大厅页。 */
    public BattleClient(Listener listener) {
        this.listener = listener;
        this.stateMachine = new BattleStateMachine(new MainThreadListener());
    }

    /** 页面切换时替换监听者；大厅跳游戏页后由游戏页接管。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 返回本机在当前房间的身份，游戏页用它识别 OVER 中的胜者。 */
    public String playerId() {
        return playerId;
    }

    /** 发送队列已关闭就表示此对象不可复用；重试需要 Activity 新建 BattleClient。 */
    public boolean isClosed() {
        return sender.isShutdown();
    }

    /** 游戏页上报自己死亡等本地事件时使用同一个对局状态机。 */
    public BattleStateMachine stateMachine() {
        return stateMachine;
    }

    /** 读取当前联机阶段，页面据此决定等待、对战或结算显示。 */
    public BattlePhase phase() {
        return stateMachine.phase();
    }

    // ==================== 连接 ====================

    /** 大厅建房入口：暂存身份/昵称/难度，连接成功后依次发送 HELLO、CREATE。 */
    public void connectForCreate(String host, int port, String playerId, String name, int difficulty) {
        this.playerId = playerId;
        this.name = name;
        this.pendingAction = PendingAction.CREATE;
        this.pendingDifficulty = difficulty;
        this.pendingRoomId = "";
        startConnection(host, port);
    }

    /** 大厅加房入口：暂存房号与身份，连接成功后依次发送 HELLO、JOIN。 */
    public void connectForJoin(String host, int port, String playerId, String name, String roomId) {
        this.playerId = playerId;
        this.name = name;
        this.pendingAction = PendingAction.JOIN;
        this.pendingRoomId = roomId == null ? "" : roomId.trim();
        startConnection(host, port);
    }

    /** 先把阶段改为 CONNECTING，再开 battle-reader 线程；调用方不会在主线程等连接。 */
    private void startConnection(String host, int port) {
        stateMachine.onConnecting();
        Thread thread = new Thread(() -> runConnection(host, port), "battle-reader");
        thread.setDaemon(true);
        thread.start();
    }

    /** 后台建连并持续 readLine；每条 JSON 投递主线程分发，退出时统一关闭并通知页面。 */
    private void runConnection(String host, int port) {
        try {
            Socket newSocket = new Socket();
            newSocket.connect(new InetSocketAddress(host, port), 5000);
            newSocket.setTcpNoDelay(true);
            socket = newSocket;

            PrintWriter writer = new PrintWriter(
                    new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8), true);
            output = writer;
            BufferedReader input = new BufferedReader(
                    new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
            running.set(true);

            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onConnected();
                }
                stateMachine.onConnected();
                sendHello();
                if (pendingAction == PendingAction.CREATE) {
                    createRoom(pendingDifficulty);
                } else if (pendingAction == PendingAction.JOIN) {
                    join(pendingRoomId, 0);
                }
                mainHandler.postDelayed(pingTask, BattleProtocol.PING_INTERVAL_MS);
            });

            String line;
            while ((line = input.readLine()) != null) {
                JsonObject message;
                try {
                    message = JsonCodec.parse(line);
                } catch (RuntimeException e) {
                    Log.w(TAG, "bad json: " + line);
                    continue;
                }
                mainHandler.post(() -> dispatch(message));
            }
        } catch (IOException e) {
            Log.w(TAG, "connection failed: " + e.getMessage());
        } finally {
            running.set(false);
            mainHandler.removeCallbacks(pingTask);
            closeQuietly(socket);
            mainHandler.post(() -> {
                stateMachine.onDisconnected();
                Listener current = listener;
                if (current != null) {
                    current.onClosed();
                }
            });
        }
    }

    // ==================== 发送 ====================

    /** 组装 JOIN 消息；大厅用指定 roomId，连接建立后的自动加房也走此方法。 */
    public void join(String roomId, int difficulty) {
        JsonObject message = message(BattleProtocol.JOIN);
        message.addProperty(BattleProtocol.FIELD_ROOM_ID, roomId == null ? "" : roomId.trim());
        message.addProperty(BattleProtocol.FIELD_DIFFICULTY, difficulty);
        send(message);
    }

    /** 建房：difficulty 由房主决定，服务端回 ROOM 带上房间号。 */
    public void createRoom(int difficulty) {
        JsonObject message = message(BattleProtocol.CREATE);
        message.addProperty(BattleProtocol.FIELD_DIFFICULTY, difficulty);
        send(message);
    }

    /** 组装本机分数/血量/击杀与存活状态；10 Hz 节流由 BattleSession 控制。 */
    public void sendState(int score, int hp, int kills, boolean alive) {
        JsonObject message = message(BattleProtocol.STATE);
        message.addProperty(BattleProtocol.FIELD_SCORE, score);
        message.addProperty(BattleProtocol.FIELD_HP, hp);
        message.addProperty(BattleProtocol.FIELD_KILLS, kills);
        message.addProperty(BattleProtocol.FIELD_ALIVE, alive);
        send(message);
    }

    /**
     * 阵亡上报。带上最终 score/kills，服务端不能再拿最多 100ms 前的 STATE 当最终成绩，
     * 否则双方都死后的 OVER 可能按旧分数裁决，和本地结算页显示的分数对不上。
     */
    public void sendDead(int score, int kills) {
        JsonObject message = message(BattleProtocol.DEAD);
        message.addProperty(BattleProtocol.FIELD_SCORE, score);
        message.addProperty(BattleProtocol.FIELD_KILLS, kills);
        send(message);
    }

    /** 主动离房：排队发送 LEAVE 后立即关闭连接；该消息可能因关闭过快而未送达。 */
    public void leave() {
        send(message(BattleProtocol.LEAVE));
        close();
    }

    /** 停止心跳、关闭 Socket 与发送队列；此 BattleClient 不能再用于下一次对局。 */
    public void close() {
        running.set(false);
        mainHandler.removeCallbacks(pingTask);
        closeQuietly(socket);
        sender.shutdown();
    }

    // ==================== 内部 ====================

    /** 连上后先报本机身份与昵称，服务端据此认识这条 Socket。 */
    private void sendHello() {
        JsonObject message = message(BattleProtocol.HELLO);
        message.addProperty(BattleProtocol.FIELD_PLAYER_ID, playerId);
        message.addProperty(BattleProtocol.FIELD_NAME, name);
        send(message);
    }

    /** 连接期间每 5 秒排队发 PING；PONG 只用于保活，不改变页面。 */
    private void sendPing() {
        if (!running.get()) {
            return;
        }
        JsonObject message = message(BattleProtocol.PING);
        message.addProperty(BattleProtocol.FIELD_T, System.currentTimeMillis());
        send(message);
        mainHandler.postDelayed(pingTask, BattleProtocol.PING_INTERVAL_MS);
    }

    /** 把已组装的 JSON 放进单线程发送队列；println 写 UTF-8 文本并补换行。 */
    private void send(JsonObject message) {
        if (!running.get()) {
            return;
        }
        PrintWriter writer = output;
        if (writer == null) {
            return;
        }
        try {
            sender.execute(() -> {
                synchronized (writer) {
                    writer.println(JsonCodec.toLine(message));
                }
            });
        } catch (RejectedExecutionException e) {
            // 已 close：丢掉这条发送即可，不能因为关闭顺序把页面带崩。
            Log.d(TAG, "send after close: " + message);
        }
    }

    /** 主线程按 type 分流：ROOM 交页面，START/成绩/结束等交状态机。 */
    private void dispatch(JsonObject message) {
        String type = message.has(BattleProtocol.FIELD_TYPE)
                ? message.get(BattleProtocol.FIELD_TYPE).getAsString() : "";
        switch (type) {
            case BattleProtocol.ROOM: {
                String roomId = string(message, BattleProtocol.FIELD_ROOM_ID);
                String status = string(message, BattleProtocol.FIELD_STATUS);
                int count = message.has(BattleProtocol.FIELD_PLAYERS)
                        ? message.getAsJsonArray(BattleProtocol.FIELD_PLAYERS).size() : 0;
                Listener current = listener;
                if (current != null) {
                    current.onRoom(roomId, status, count);
                }
                break;
            }
            case BattleProtocol.START: {
                int difficulty = message.has(BattleProtocol.FIELD_DIFFICULTY)
                        ? message.get(BattleProtocol.FIELD_DIFFICULTY).getAsInt() : 2;
                long seed = BattleMessageParser.startSeed(message);
                stateMachine.onStart(difficulty, seed);
                break;
            }
            case BattleProtocol.OPPONENT:
                stateMachine.onOpponentState(BattleMessageParser.opponent(message));
                break;
            case BattleProtocol.PEER_DEAD:
                stateMachine.onPeerDead(BattleMessageParser.opponent(message));
                break;
            case BattleProtocol.PEER_LEFT:
                stateMachine.onPeerLeft();
                break;
            case BattleProtocol.OVER:
                stateMachine.onBattleOver(BattleMessageParser.over(message));
                break;
            case BattleProtocol.ERROR:
                stateMachine.onError(string(message, BattleProtocol.FIELD_CODE),
                        string(message, BattleProtocol.FIELD_MESSAGE));
                break;
            case BattleProtocol.PONG:
            case BattleProtocol.WELCOME:
            default:
                // PONG 只做保活；WELCOME 的 playerId 客户端本来就有，不需要处理。
                break;
        }
    }

    /** 每条协议消息先放 type 字段，再由具体发送方法添加业务字段。 */
    private static JsonObject message(String type) {
        JsonObject message = new JsonObject();
        message.addProperty(BattleProtocol.FIELD_TYPE, type);
        return message;
    }

    /** 可选字符串字段缺失或为 JSON null 时返回空字符串。 */
    private static String string(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString() : "";
    }

    /** 关闭读循环使用的 Socket；异常仅代表清理失败，不再向页面抛出。 */
    private static void closeQuietly(Socket socket) {
        if (socket == null) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败无补救动作
        }
    }

    /**
     * 把状态机事件投递给页面。每次任务执行时才读取当前 listener，
     * 这样大厅跳游戏页后的 START/OVER 等事件交给新页面，避免投递时固定旧页面。
     */
    private final class MainThreadListener implements BattleStateMachine.Listener {

        @Override
        public void onPhaseChanged(BattlePhase phase) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onPhaseChanged(phase);
                }
            });
        }

        @Override
        public void onStart(int difficulty, long seed) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onStart(difficulty, seed);
                }
            });
        }

        @Override
        public void onOpponentState(edu.hitsz.aircraftwar.core.battle.OpponentState state) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onOpponentState(state);
                }
            });
        }

        @Override
        public void onPeerDead(edu.hitsz.aircraftwar.core.battle.OpponentState state) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onPeerDead(state);
                }
            });
        }

        @Override
        public void onPeerLeft() {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onPeerLeft();
                }
            });
        }

        @Override
        public void onBattleOver(edu.hitsz.aircraftwar.core.battle.BattleResult result) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onBattleOver(result);
                }
            });
        }

        @Override
        public void onError(String code, String message) {
            mainHandler.post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onError(code, message);
                }
            });
        }
    }
}
