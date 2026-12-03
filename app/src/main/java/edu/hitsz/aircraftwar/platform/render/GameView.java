package edu.hitsz.aircraftwar.platform.render;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import edu.hitsz.aircraftwar.core.config.GameConfig;
import edu.hitsz.aircraftwar.core.logic.GameLogic;
import edu.hitsz.aircraftwar.platform.input.TouchController;
import edu.hitsz.aircraftwar.platform.resource.ImageStore;

/**
 * 游戏画面：SurfaceView + 固定步长游戏循环线程。
 *
 * <p>迁移说明：替代桌面版 {@code Game extends JPanel} + {@code java.util.Timer}（commit 50474cc）。
 * 桌面版是"Timer 线程推进逻辑 + 事件线程 repaint"，两个线程都会碰状态；
 * 这里改成**单一循环线程**：敌机、子弹、碰撞等世界状态都在同一线程先 {@code tick()} 再绘制。
 * UI 线程只负责生命周期与触摸；触摸会更新英雄坐标，因此不把“绝对无并发”作为设计保证。
 *
 * <p>坐标映射：逻辑画布宽固定 512、高按屏幕比例注入（见 {@link GameConfig#WINDOW_HEIGHT}），
 * 触摸坐标反向换算，游戏内数值一律不改——这样不同分辨率手机上判定与桌面版一致。
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable, TouchController.Mapper {

    /** Surface 的生命周期入口与双缓冲画布入口。 */
    private final SurfaceHolder holder;
    /** APK 图片资源的解码缓存，避免渲染循环反复创建 Bitmap。 */
    private final ImageStore images;
    /** 只负责把当前逻辑状态画到 Canvas，不负责推进游戏。 */
    private final GameRenderer renderer;

    // UI 线程写、game-loop 线程读；volatile 保证停止信号对循环线程立即可见。
    private volatile boolean running;
    /** 独立的逻辑/渲染线程；不能在 Android 主线程里执行 while 循环。 */
    private Thread loopThread;

    /** 纯 Java 游戏状态；由 Fragment 根据难度创建后注入。 */
    private GameLogic game;
    /** 把 MotionEvent 转成逻辑坐标并移动英雄机。 */
    private TouchController touchController;

    // 视口换算：surface 按视口等比固定（宽度 ≤720），放大交给系统合成器；触摸用 viewScale 反算
    private float viewScale = 1f;
    private final float[] logicPoint = new float[2];

    public GameView(Context context) {
        // 代码中 new GameView(context) 时统一转到完整构造器，避免初始化逻辑写两份。
        this(context, null);
    }

    public GameView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // SurfaceView 自带 SurfaceHolder；后续通过它注册回调和取得 Canvas。
        holder = getHolder();
        // Surface 的创建/尺寸变化/销毁都由系统通知 Callback，不能假设构造完成就能 lockCanvas。
        holder.addCallback(this);
        // Resources 由 Context 提供；ImageStore 不保存 Activity，避免页面引用泄漏。
        images = new ImageStore(context.getResources());
        // Renderer 通过 ImageStore 取得位图，自己不关心 Android 资源 id。
        renderer = new GameRenderer(images);
    }

    /**
     * 绑定逻辑层。应在 View 加入窗口、触发 {@link #surfaceCreated} 之前调用，
     * 保证循环线程启动时已经有可推进和绘制的游戏对象。
     *
     * @param game 具体难度实例
     */
    public void setGame(GameLogic game) {
        // 保存同一个 GameLogic，使 tick、绘制和触摸操作针对同一份世界状态。
        this.game = game;
        // Controller 只依赖英雄机和坐标换算接口，不依赖整个 GameView 实现。
        this.touchController = new TouchController(game.getHeroAircraft(), this);
    }

    @Override
    public void surfaceCreated(SurfaceHolder surfaceHolder) {
        // 只有收到 surfaceCreated 后 Surface 才可绘制；构造函数和 onAttachedToWindow 都不能替代此判断。
        // Surface 缓冲按视口比例固定，但宽度压到 720：铺满屏幕的同时，
        // 每帧只写 720×1600 ≈ 1.15M 像素，而不是 1080×2400 ≈ 2.6M。
        // S1 实测过"画满整屏"就是 12fps 的元凶，放大交给系统合成器最省。
        // 宽度下限 512 保证逻辑画布不被缩小，上限 720 控制每帧填充像素数。
        int surfaceWidth = Math.max(GameConfig.WINDOW_WIDTH, Math.min(720, getWidth()));
        // 用逻辑画布的宽高比推导缓冲高度，避免图像被非等比拉伸。
        int surfaceHeight = Math.round(surfaceWidth * (float) GameConfig.WINDOW_HEIGHT
                / GameConfig.WINDOW_WIDTH);
        // 固定的是 Surface 后台缓冲尺寸，不是 View 在布局中的尺寸；系统负责把缓冲合成到 View。
        surfaceHolder.setFixedSize(surfaceWidth, surfaceHeight);
        // 先发布运行标志，再启动线程；新线程进入 run() 后能立即读到 true。
        running = true;
        // 线程名会显示在日志和性能分析器中，便于区分 Android 主线程。
        loopThread = new Thread(this, "game-loop");
        // start() 才会创建新线程并回调 run()；直接调用 run() 会堵塞主线程。
        loopThread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder surfaceHolder, int format, int width, int height) {
        // width/height 是 Surface 缓冲尺寸；触摸发生在 View 坐标系，所以换算仍使用 getWidth()。
        updateViewport();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder surfaceHolder) {
        // Surface 即将失效，必须先让 loopThread 退出，之后才允许系统回收底层缓冲。
        stopLoop();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        // 保留父类对尺寸变化的内部处理，再刷新本项目自己的坐标比例。
        super.onSizeChanged(w, h, oldw, oldh);
        updateViewport();
    }

    @Override
    public void run() {
        // elapsedRealtime 使用单调时钟，不受用户修改系统时间影响，适合算帧间隔。
        long windowStart = SystemClock.elapsedRealtime();
        // 统计窗口内已经提交的帧数，只用于日志，不参与游戏规则。
        int frames = 0;
        // 上一轮循环的时间戳，用于计算这次应补多少逻辑时间。
        long lastFrame = SystemClock.elapsedRealtime();
        // 尚未消费的真实时间；满一个 TICK_MS 才推进一次确定性逻辑。
        long accumulator = 0;

        while (running) {
            // 记录本轮起点，既用于累计逻辑时间，也用于计算本轮执行成本。
            long now = SystemClock.elapsedRealtime();
            // 把两轮之间经过的毫秒累加，渲染偶尔变慢也不会立刻改变游戏速度。
            accumulator += now - lastFrame;
            // 更新基准，下一轮只累计新的时间差。
            lastFrame = now;

            // 固定步长：不管渲染多慢，逻辑保持 25 次/秒。
            // 掉帧时一帧最多补 4 步（160ms），再多就丢弃积压，避免越积越卡。
            // 记录本帧补过几次 tick，用于实施“最多追 4 步”的保护。
            int steps = 0;
            while (accumulator >= GameConfig.TICK_MS && steps < 4) {
                // Surface 可能先于逻辑绑定；游戏结束后也不再改变世界状态。
                if (game != null && !game.isGameOver()) {
                    game.tick();
                }
                // 每推进一次逻辑，就消费一个固定时间片。
                accumulator -= GameConfig.TICK_MS;
                steps++;
            }
            if (steps == 4) {
                // 丢掉过量积压，避免性能恢复后连续补帧造成“螺旋式卡顿”。
                accumulator = 0;
            }

            // 逻辑更新完成后再画，当前帧展示的是最新且完整的一份状态。
            renderFrame();
            // 只有执行过一次绘制尝试才计入统计窗口。
            frames++;

            // 每 50 帧（约 2 秒）打一条实测帧率，用于验收时对比桌面版
            if (frames >= 50) {
                // 统计 50 帧实际耗时，再换算为每秒帧数。
                long elapsed = SystemClock.elapsedRealtime() - windowStart;
                Log.i("AircraftWar", "fps≈" + String.format(java.util.Locale.US, "%.1f", frames * 1000f / elapsed)
                        + " (" + frames + " 帧 / " + elapsed + "ms)");
                // 清空计数并重设窗口起点，开始下一组 50 帧统计。
                frames = 0;
                windowStart = SystemClock.elapsedRealtime();
            }

            // 本轮已用掉的时间不能再 sleep，否则实际周期会大于 TICK_MS。
            long cost = SystemClock.elapsedRealtime() - now;
            // 剩余预算为正才休眠；执行超时时直接进入下一轮追赶。
            long sleep = GameConfig.TICK_MS - cost;
            if (sleep > 0) {
                // Android 的 SystemClock.sleep 基于单调时钟，且会保留线程中断状态。
                SystemClock.sleep(sleep);
            }
        }
    }

    private void renderFrame() {
        Canvas canvas = null;
        try {
            // lockCanvas 取得 Surface 的后备缓冲并加锁；可能因 Surface 正在变化而返回 null。
            canvas = holder.lockCanvas();
            if (canvas != null && game != null) {
                // Surface 宽度是 720、逻辑宽 512：缩放由渲染层一次性完成，不再有 letterbox 偏移
                // 只由宽度计算一个等比缩放值，高度按同一比例自然铺满。
                float scale = canvas.getWidth() / (float) GameConfig.WINDOW_WIDTH;
                // 偏移为 0，逻辑画布左上角与 Surface 左上角重合。
                renderer.draw(canvas, game, scale, 0f, 0f);
            }
        } finally {
            if (canvas != null) {
                // 无论绘制是否异常都要提交/解锁，否则后续帧无法再次取得 Canvas。
                holder.unlockCanvasAndPost(canvas);
            }
        }
    }

    /**
     * 触摸换算：视图坐标按 viewScale 折算回 512×视口高 的逻辑坐标。
     * surface 缓冲是固定尺寸，与视图尺寸无关，所以不能用 surface 尺寸算。
     */
    private void updateViewport() {
        // getWidth() 是用户真正触摸的 View 宽度，而不是固定后的缓冲宽度。
        int viewWidth = getWidth();
        if (viewWidth > 0) {
            // viewScale 表示 1 个逻辑单位在屏幕上占多少像素。
            viewScale = viewWidth / (float) GameConfig.WINDOW_WIDTH;
        }
    }

    @Override
    public boolean mapToLogic(float viewX, float viewY, float[] out) {
        if (viewScale <= 0f) {
            return false;
        }
        // 除以显示倍率，把 Android 像素坐标还原成 core 使用的逻辑坐标。
        out[0] = viewX / viewScale;
        out[1] = viewY / viewScale;
        // 此方法只负责换算；是否越出逻辑画布由 TouchController 统一判断。
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (touchController == null) {
            return super.onTouchEvent(event);
        }
        // 返回 true 表示本 View 持续接收本次手势后续事件；未处理的事件再交给父类默认逻辑。
        return touchController.onTouch(event) || super.onTouchEvent(event);
    }

    /**
     * 生命周期：Activity onPause 调用，停循环线程。
     */
    public void pause() {
        // Fragment 生命周期和暂停菜单都复用同一个安全停线程入口。
        stopLoop();
    }

    /**
     * 生命周期：Activity onResume 调用。Surface 仍有效时恢复循环。
     */
    public void resume() {
        if (!running && holder.getSurface() != null && holder.getSurface().isValid()) {
            // 复用 surfaceCreated 的尺寸设置与启动流程，避免恢复逻辑分叉。
            surfaceCreated(holder);
        }
    }

    private void stopLoop() {
        // volatile 写入会被循环线程看见，使 while(running) 在下一轮退出。
        running = false;
        if (loopThread != null) {
            try {
                // join 等待线程真正离开 run；只改 running 而不等，Surface 销毁后仍可能多画一帧。
                loopThread.join(1000);
            } catch (InterruptedException e) {
                // 恢复中断标志，让上层仍能知道当前线程曾被请求中断。
                Thread.currentThread().interrupt();
            }
            // 清空引用表示当前没有可复用的旧线程；恢复时必须创建新 Thread。
            loopThread = null;
        }
    }
}
