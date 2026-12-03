package edu.hitsz.aircraftwar.platform.render;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;

import edu.hitsz.aircraftwar.core.aircraft.AbstractAircraft;
import edu.hitsz.aircraftwar.core.aircraft.Boss;
import edu.hitsz.aircraftwar.core.aircraft.HeroAircraft;
import edu.hitsz.aircraftwar.core.basic.AbstractFlyingObject;
import edu.hitsz.aircraftwar.core.bullet.BaseBullet;
import edu.hitsz.aircraftwar.core.config.GameConfig;
import edu.hitsz.aircraftwar.core.logic.GameLogic;
import edu.hitsz.aircraftwar.core.logic.PlayerLevelManager;
import edu.hitsz.aircraftwar.platform.resource.ImageStore;

/**
 * 逐帧绘制：原来 {@code Game.paint(Graphics)} 的内容 1:1 搬到 Canvas 上。
 *
 * <p>迁移说明：来自 {@code edu.hitsz.application.Game#paint}（commit 50474cc）。
 * 绘图顺序（背景→道具→我方子弹→敌方子弹→敌机→英雄机→HUD）与坐标公式原样保留；
 * 背景滚动值 {@code backGroundTop} 归渲染层所有，因为它是视觉状态而不是游戏状态。
 *
 * <p>性能取舍：世界画面先画到 {@code 512×WINDOW_HEIGHT} 的离屏位图，再整块放大贴到屏幕，
 * 避免每帧对"两张全屏背景"做缩放采样（模拟器软件渲染下这是主要开销）。
 * HUD 单独以屏幕分辨率绘制，文字不会被放大糊掉。
 *
 * <p>视口（S2 修复）：逻辑高度由 {@link GameConfig#WINDOW_HEIGHT} 决定。手机屏比 2:3 更高，
 * 所以背景按"高度铺满、左右裁切"（centerCrop）画，战场向上下延伸，不再出现黑边。
 */
public final class GameRenderer {

    private static final int HUD_INK = Color.rgb(34, 48, 74);
    private static final int HUD_PAPER = Color.rgb(255, 248, 230);
    private static final int HUD_YELLOW = Color.rgb(255, 201, 77);
    private static final int HUD_GREEN = Color.rgb(95, 194, 74);
    private static final int HUD_BLUE = Color.rgb(112, 183, 255);
    private static final int HUD_RED = Color.rgb(229, 72, 77);

    /** 逻辑素材枚举到 Android Bitmap 的唯一转换入口。 */
    private final ImageStore images;

    /** 绘制位图使用，开启过滤以改善整体放大后的边缘。 */
    private final Paint worldPaint = new Paint();
    /** 绘制 HUD 文字使用，可反复修改字号、颜色和对齐方式。 */
    private final Paint hudPaint = new Paint();
    /** 绘制面板、血条和遮罩等几何图形。 */
    private final Paint barPaint = new Paint();
    /** 复用的目标矩形，避免每帧为 frameBuffer 创建新 Rect。 */
    private final Rect dst = new Rect();

    /** 512×WINDOW_HEIGHT 世界画布，懒创建（视口变化时重建）。 */
    private Bitmap frameBuffer;
    private Canvas frameCanvas;
    private int frameBufferHeight = -1;

    /** 按视口缩放后的背景缓存（centerCrop）：换背景或换视口时重建，避免逐帧采样。 */
    private Bitmap scaledBackground;
    private int scaledBackgroundIndex = -1;
    private int scaledBackgroundHeight = -1;

    /** 背景滚动偏移，对应桌面版 {@code Game.backGroundTop}。 */
    private int backgroundTop = 0;

    public GameRenderer(ImageStore images) {
        // 通过构造器注入资源仓库，Renderer 不自行访问 Context。
        this.images = images;
        // 离屏位图要放大贴到 Surface（512 → 720），开双线性过滤，边缘不出锯齿
        worldPaint.setFilterBitmap(true);
        // HUD 使用系统粗体，不额外打包字体资源。
        hudPaint.setTypeface(Typeface.DEFAULT_BOLD);
        hudPaint.setColor(Color.WHITE);
        // 文字与圆角几何开启抗锯齿，提升缩放后可读性。
        hudPaint.setAntiAlias(true);
        barPaint.setAntiAlias(true);
    }

    /**
     * 画一帧。
     *
     * @param canvas   目标画布（已由 GameView 加锁）
     * @param game     逻辑状态
     * @param scale    逻辑像素 → 屏幕像素的缩放
     * @param offsetX  letterbox 左偏移
     * @param offsetY  letterbox 上偏移
     */
    public void draw(Canvas canvas, GameLogic game, float scale, float offsetX, float offsetY) {
        // 视口高度可能在进入游戏时改变，因此每帧先确认离屏缓冲尺寸匹配。
        ensureBuffer();

        // 1) 世界层：512×视口高 上按逻辑坐标 1:1 画，不做任何缩放采样
        // 先清空上一帧像素；背景异常时黑色也能成为明确兜底。
        frameCanvas.drawColor(Color.BLACK);
        // 背景先画，后续对象自然覆盖在其上方。
        drawBackground(frameCanvas, game.getBackgroundIndex());
        // 道具、子弹、敌机和英雄按固定层级绘制，保持桌面版遮挡关系。
        for (AbstractFlyingObject drop : game.getDrops()) {
            draw(frameCanvas, drop);
        }
        for (BaseBullet bullet : game.getHeroBullets()) {
            draw(frameCanvas, bullet);
        }
        for (BaseBullet bullet : game.getEnemyBullets()) {
            draw(frameCanvas, bullet);
        }
        for (AbstractAircraft enemy : game.getEnemyAircrafts()) {
            draw(frameCanvas, enemy);
        }
        draw(frameCanvas, game.getHeroAircraft());

        // 2) 整块放大贴到屏幕（letterbox 居中）
        // 逻辑画布四边乘 scale 后取整，得到 Surface 上的目标像素矩形。
        dst.set(Math.round(offsetX), Math.round(offsetY),
                Math.round(offsetX + GameConfig.WINDOW_WIDTH * scale),
                Math.round(offsetY + GameConfig.WINDOW_HEIGHT * scale));
        // source=null 表示使用整张 frameBuffer，再一次性缩放到 dst。
        canvas.drawBitmap(frameBuffer, null, dst, worldPaint);

        // 3) HUD：直接按屏幕分辨率画，保证文字清晰
        // save/restore 把 HUD 的坐标变换限制在当前代码块，防止污染下一帧的 Canvas 状态。
        canvas.save();
        // 先平移到游戏内容起点，再对逻辑 HUD 坐标做统一缩放。
        canvas.translate(offsetX, offsetY);
        // HUD 仍用 512 宽的逻辑坐标描述，但最终由 Canvas 一次缩放到 Surface 像素。
        canvas.scale(scale, scale);
        drawHud(canvas, game);
        // 恢复 save 前的矩阵和裁剪区，Surface Canvas 不把变换带到下一帧。
        canvas.restore();
    }

    private void ensureBuffer() {
        if (frameBuffer == null || frameBufferHeight != GameConfig.WINDOW_HEIGHT) {
            if (frameBuffer != null && !frameBuffer.isRecycled()) {
                // 视口高度变化时主动回收旧的大位图，避免同时占用两份 ARGB_8888 缓冲。
                frameBuffer.recycle();
            }
            // ARGB_8888 每像素 4 字节，换取完整颜色和透明度精度。
            frameBuffer = Bitmap.createBitmap(GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT,
                    Bitmap.Config.ARGB_8888);
            // 以位图为绘制目标创建离屏 Canvas，世界对象都画到这里。
            frameCanvas = new Canvas(frameBuffer);
            // 记住创建时高度，下次可快速判断是否需要重建。
            frameBufferHeight = GameConfig.WINDOW_HEIGHT;
        }
    }

    /**
     * 背景：先把原图按"高度铺满"缩放一次并缓存（centerCrop），再上下拼接两张做滚动。
     *
     * <p>为什么不直接把 512×768 的图铺到 512×1138 的画布上：那样底下会露黑；
     * 而每帧现做缩放采样又是 S1 定位到的性能大头，所以只缩放一次。
     */
    private void drawBackground(Canvas canvas, int backgroundIndex) {
        // 取得已经按当前逻辑高度 centerCrop 的背景缓存。
        Bitmap bg = scaledBackground(backgroundIndex);
        if (bg == null) {
            canvas.drawColor(Color.BLACK);
            return;
        }
        // 宽度超出 512 时左右各裁一半：保持纵向比例，不把地形拉长
        // 缩放后通常比逻辑宽更宽，负 dx 会把左右等量裁出画布。
        int dx = (GameConfig.WINDOW_WIDTH - bg.getWidth()) / 2;
        // 两张同图首尾拼接；backgroundTop 上移时始终有一张覆盖视口。
        canvas.drawBitmap(bg, dx, backgroundTop - GameConfig.WINDOW_HEIGHT, worldPaint);
        canvas.drawBitmap(bg, dx, backgroundTop, worldPaint);
        // 每个渲染帧向下滚动 1 逻辑像素，形成飞行视觉效果。
        backgroundTop += 1;
        if (backgroundTop >= GameConfig.WINDOW_HEIGHT) {
            // 滚过完整一屏后回到 0，两张相同背景使回绕无跳缝。
            backgroundTop = 0;
        }
    }

    private Bitmap scaledBackground(int backgroundIndex) {
        if (scaledBackground != null
                && scaledBackgroundIndex == backgroundIndex
                && scaledBackgroundHeight == GameConfig.WINDOW_HEIGHT
                && !scaledBackground.isRecycled()) {
            // 背景索引、视口高度和回收状态都匹配时直接复用。
            return scaledBackground;
        }
        // ImageStore 返回 drawable-nodpi 原图，不受设备密度自动缩放。
        Bitmap source = images.background(backgroundIndex);
        if (source == null) {
            return null;
        }
        // 以高度为基准铺满长屏；宽度保持同比例，超出部分再居中裁切。
        float scale = GameConfig.WINDOW_HEIGHT / (float) source.getHeight();
        int width = Math.round(source.getWidth() * scale);
        // createScaledBitmap 只在背景/视口变化时执行；true 开启过滤，避免拉伸后的明显锯齿。
        Bitmap scaled = Bitmap.createScaledBitmap(source, width, GameConfig.WINDOW_HEIGHT, true);
        if (scaledBackground != null && !scaledBackground.isRecycled()) {
            // 旧缓存不会再被绘制，主动释放其 native 像素内存。
            scaledBackground.recycle();
        }
        // 同步更新位图和它对应的两个缓存键。
        scaledBackground = scaled;
        scaledBackgroundIndex = backgroundIndex;
        scaledBackgroundHeight = GameConfig.WINDOW_HEIGHT;
        return scaledBackground;
    }

    private void draw(Canvas canvas, AbstractFlyingObject object) {
        if (object.notValid()) {
            // 已销毁对象可能仍等待 core 下一轮清理，渲染层先跳过它。
            return;
        }
        // core 只暴露 Sprite 枚举，Android Bitmap 在这里才被取出。
        Bitmap bitmap = images.get(object.getSprite());
        // 领域对象坐标表示中心点，Canvas.drawBitmap 需要左上角，所以减半宽高。
        canvas.drawBitmap(bitmap,
                object.getLocationX() - object.getWidth() / 2f,
                object.getLocationY() - object.getHeight() / 2f,
                worldPaint);
    }

    private void drawHud(Canvas canvas, GameLogic game) {
        // 缓存本帧频繁读取的两个对象，后续公式更易读。
        HeroAircraft hero = game.getHeroAircraft();
        PlayerLevelManager level = game.getLevelManager();

        // 两块小底板只占顶部，不把游戏画面盖成表单。
        barPaint.setColor(Color.argb(210, 255, 248, 230));
        canvas.drawRoundRect(12, 12, 213, 91, 14, 14, barPaint);
        canvas.drawRoundRect(299, 12, 500, 91, 14, 14, barPaint);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(2f);
        barPaint.setColor(HUD_INK);
        canvas.drawRoundRect(12, 12, 213, 91, 14, 14, barPaint);
        canvas.drawRoundRect(299, 12, 500, 91, 14, 14, barPaint);
        barPaint.setStyle(Paint.Style.FILL);

        hudPaint.setColor(HUD_INK);
        hudPaint.setTextSize(16f);
        canvas.drawText("SCORE", 25, 31, hudPaint);
        hudPaint.setTextSize(29f);
        canvas.drawText(String.valueOf(game.getScore()), 25, 61, hudPaint);
        hudPaint.setTextSize(15f);
        canvas.drawText("击杀 " + game.getEnemiesKilled() + "  ·  "
                + game.getDifficultyName(game.getDifficultyLevel()), 25, 80, hudPaint);

        // HP 比例被夹到 0..1，异常数值也不会把血条画出边界。
        float hpFraction = hero.getMaxHp() <= 0 ? 0f
                : Math.max(0f, Math.min(1f, hero.getHp() / (float) hero.getMaxHp()));
        hudPaint.setTextSize(15f);
        canvas.drawText("HP  " + hero.getHp() + "/" + hero.getMaxHp(), 312, 31, hudPaint);
        drawBar(canvas, 312, 38, 175, 9, hpFraction, hpFraction < 0.3f ? HUD_RED : HUD_GREEN);
        canvas.drawText("LV." + level.getLevel() + "  ·  EXP", 312, 64, hudPaint);
        // 经验数值右对齐到面板边缘，画完立即恢复 LEFT，避免影响后续文本。
        hudPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(level.getExp() + "/" + level.getCurrentThreshold(), 487, 64, hudPaint);
        hudPaint.setTextAlign(Paint.Align.LEFT);
        drawBar(canvas, 312, 71, 175, 7, (float) level.getExpProgress(), HUD_BLUE);

        for (AbstractAircraft enemy : game.getEnemyAircrafts()) {
            // 不在 GameLogic 复制 Boss 状态：从敌机列表找到当前有效 Boss 即可。
            if (enemy instanceof Boss && !enemy.notValid()) {
                float bossFraction = enemy.getMaxHp() <= 0 ? 0f
                        : Math.max(0f, Math.min(1f, enemy.getHp() / (float) enemy.getMaxHp()));
                barPaint.setColor(Color.argb(225, 34, 48, 74));
                canvas.drawRoundRect(80, 105, 432, 132, 12, 12, barPaint);
                drawBar(canvas, 89, 114, 334, 9, bossFraction, HUD_RED);
                hudPaint.setColor(HUD_PAPER);
                hudPaint.setTextSize(13f);
                canvas.drawText("BOSS", 92, 129, hudPaint);
                // 规则同一时刻只需显示一条 Boss 血条，找到后停止扫描。
                break;
            }
        }

        if (game.isGameOver()) {
            // 半透明深色遮罩压低战场细节，再在中心绘制结算提示。
            barPaint.setColor(Color.argb(150, 12, 25, 48));
            canvas.drawRect(0, 0, GameConfig.WINDOW_WIDTH, GameConfig.WINDOW_HEIGHT, barPaint);
            hudPaint.setColor(HUD_YELLOW);
            hudPaint.setTextAlign(Paint.Align.CENTER);
            hudPaint.setTextSize(36f);
            canvas.drawText("战斗结束", GameConfig.WINDOW_WIDTH / 2f,
                    GameConfig.WINDOW_HEIGHT / 2f, hudPaint);
            hudPaint.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void drawBar(Canvas canvas, float x, float y, float width, float height,
                         float fraction, int fillColor) {
        barPaint.setColor(HUD_INK);
        canvas.drawRoundRect(x, y, x + width, y + height, height / 2, height / 2, barPaint);
        barPaint.setColor(fillColor);
        float inset = 2f;
        // 内层宽度扣掉左右 inset，并再次夹紧比例防止越界。
        float fillWidth = Math.max(0f, (width - 2 * inset) * Math.max(0f, Math.min(1f, fraction)));
        if (fillWidth > 0f) {
            // 比例为 0 时跳过内层，避免绘制退化的圆角矩形。
            canvas.drawRoundRect(x + inset, y + inset, x + inset + fillWidth,
                    y + height - inset, (height - 2 * inset) / 2,
                    (height - 2 * inset) / 2, barPaint);
        }
    }

    /**
     * 重开时复位背景滚动（S2 重玩入口用）。
     */
    public void resetBackground() {
        // 新一局从背景拼接起点开始，避免继承上一局的视觉偏移。
        backgroundTop = 0;
    }
}
