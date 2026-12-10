package edu.hitsz.aircraftwar.network;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 云排行榜接口：POST 上传、GET 拉榜（实验5_V3 p16–p18）。
 *
 * <p>OkHttp 的 {@code enqueue} 自己切子线程，回调在子线程；这里统一把结果再
 * {@link Handler#post} 回主线程，页面拿到的永远是可安全改 View 的线程上下文。
 *
 * <p>失败只回调 message，不抛异常：本地 SQLite 才是真相源，云榜拉不到不该影响可玩性。
 */
public final class RankingApi {

    private static final String TAG = "RankingApi";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    public interface ResultCallback<T> {
        void onSuccess(T result);

        void onFailure(String message);
    }

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final String baseUrl;

    public RankingApi(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public void fetchTop(int limit, ResultCallback<List<CloudRank>> callback) {
        Request request = new Request.Builder()
                .url(baseUrl + "/api/ranks?limit=" + limit)
                .get()
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful() || body == null) {
                        postFailure(callback, "HTTP " + response.code());
                        return;
                    }
                    String json = body.string();
                    Type type = new TypeToken<List<CloudRank>>() {
                    }.getType();
                    List<CloudRank> ranks = JsonCodec.gson().fromJson(json, type);
                    List<CloudRank> result = ranks == null ? Collections.emptyList() : ranks;
                    mainHandler.post(() -> callback.onSuccess(result));
                } catch (IOException | RuntimeException e) {
                    postFailure(callback, e.getMessage());
                }
            }
        });
    }

    public void upload(String name, int score, int difficulty, ResultCallback<Boolean> callback) {
        JsonObject payload = new JsonObject();
        payload.addProperty("name", displayName(name));
        payload.addProperty("score", score);
        payload.addProperty("difficulty", difficulty);
        postJson("/api/ranks", payload, callback);
    }

    // ==================== S5 每日挑战 ====================

    /**
     * 探活：主菜单用它决定"每日挑战"入口是否可用（断网置灰 + 说明原因）。
     *
     * <p>GET {@code /health}，2xx 即视为可用；失败回调不区分具体原因，页面统一提示网络不可用。
     */
    public void ping(ResultCallback<Boolean> callback) {
        Request request = new Request.Builder()
                .url(baseUrl + "/health")
                .get()
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (ResponseBody body = response.body()) {
                    boolean ok = response.isSuccessful();
                    mainHandler.post(() -> {
                        if (ok) {
                            callback.onSuccess(Boolean.TRUE);
                        } else {
                            callback.onFailure("HTTP " + response.code());
                        }
                    });
                } catch (RuntimeException e) {
                    postFailure(callback, e.getMessage());
                }
            }
        });
    }

    /** 拉取某日的全服日榜（服务端按 day 切分，客户端不重排）。 */
    public void fetchDailyTop(String day, int limit,
                              ResultCallback<List<CloudRank>> callback) {
        Request request = new Request.Builder()
                .url(baseUrl + "/api/daily/ranks?day=" + day + "&limit=" + limit)
                .get()
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful() || body == null) {
                        postFailure(callback, "HTTP " + response.code());
                        return;
                    }
                    Type type = new TypeToken<List<CloudRank>>() {
                    }.getType();
                    List<CloudRank> ranks = JsonCodec.gson().fromJson(body.string(), type);
                    List<CloudRank> result = ranks == null ? Collections.emptyList() : ranks;
                    mainHandler.post(() -> callback.onSuccess(result));
                } catch (IOException | RuntimeException e) {
                    postFailure(callback, e.getMessage());
                }
            }
        });
    }

    /** 上传当日成绩；day 必须是 {@code yyyy-MM-dd}（服务端按北京时间切分）。 */
    public void uploadDaily(String day, String name, int score, int difficulty,
                            ResultCallback<Boolean> callback) {
        JsonObject payload = new JsonObject();
        payload.addProperty("day", day);
        payload.addProperty("name", displayName(name));
        payload.addProperty("score", score);
        payload.addProperty("difficulty", difficulty);
        postJson("/api/daily/ranks", payload, callback);
    }

    private static String displayName(String name) {
        return name == null || name.isEmpty() ? "无名机长" : name;
    }

    /** 两个上传接口只差路径与 payload，POST + 行 JSON 的公共实现收在这里。 */
    private void postJson(String path, JsonObject payload, ResultCallback<Boolean> callback) {
        RequestBody body = RequestBody.create(JsonCodec.toLine(payload), JSON);
        Request request = new Request.Builder()
                .url(baseUrl + path)
                .post(body)
                .build();
        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (ResponseBody responseBody = response.body()) {
                    boolean ok = response.isSuccessful();
                    mainHandler.post(() -> {
                        if (ok) {
                            callback.onSuccess(Boolean.TRUE);
                        } else {
                            callback.onFailure("HTTP " + response.code());
                        }
                    });
                } catch (RuntimeException e) {
                    postFailure(callback, e.getMessage());
                }
            }
        });
    }

    private <T> void postFailure(ResultCallback<T> callback, String message) {
        Log.w(TAG, "request failed: " + message);
        mainHandler.post(() -> callback.onFailure(message == null ? "网络不可用" : message));
    }
}
