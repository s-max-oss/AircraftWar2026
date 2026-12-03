package edu.hitsz.aircraftwar.platform.input;

import android.view.MotionEvent;

import edu.hitsz.aircraftwar.core.aircraft.HeroAircraft;
import edu.hitsz.aircraftwar.core.config.GameConfig;

/**
 * 触摸控制英雄机。
 *
 * <p>迁移说明：替代桌面版 {@code HeroController}（commit 50474cc，{@code MouseAdapter.mouseDragged}）。
 * 原实现只响应拖动，且坐标越界直接丢弃；这里保留"越界忽略"的语义，
 * 额外接受 {@code ACTION_DOWN}（手指刚落下就吸附，移动端手感更好），
 * 逻辑坐标仍是 512×视口高，屏幕坐标由 {@link Mapper} 换算，游戏内数值一律不改。
 *
 * @author hitsz
 */
public class TouchController {

    /** 视图坐标 → 逻辑坐标的换算，由 {@code GameView} 提供。 */
    public interface Mapper {
        /**
         * @param viewX 视图 X（像素）
         * @param viewY 视图 Y（像素）
         * @param out   输出数组，长度 ≥ 2，写入逻辑坐标
         * @return 是否落在逻辑画布内
         */
        boolean mapToLogic(float viewX, float viewY, float[] out);
    }

    /** 被控制的 core 英雄机；控制器只改它的位置，不推进其他游戏状态。 */
    private final HeroAircraft hero;
    /** 由 GameView 实现的坐标转换策略，隔离屏幕尺寸细节。 */
    private final Mapper mapper;
    /** 重用输出数组，避免每个 MOVE 事件都分配一个临时对象。 */
    private final float[] point = new float[2];

    public TouchController(HeroAircraft hero, Mapper mapper) {
        // 构造后两项依赖不再改变，保证一次手势始终操作同一架飞机和同一坐标系。
        this.hero = hero;
        this.mapper = mapper;
    }

    /**
     * 处理一次触摸事件。
     *
     * @param event 触摸事件
     * @return 是否消费（按下/移动都消费，避免父容器拦截）
     */
    public boolean onTouch(MotionEvent event) {
        // getActionMasked 去掉多指 pointer 索引位；即使以后扩展多点触控，动作类型仍能正确判断。
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE) {
            return false;
        }
        // getX/getY 是相对 GameView 左上角的像素坐标，必须先反算，不能直接写入 core。
        if (!mapper.mapToLogic(event.getX(), event.getY(), point)) {
            // 原桌面版：超出窗口就忽略这次移动
            // 仍返回 true 保持本次手势的事件归属；返回 false 可能让父容器中途接管。
            return true;
        }
        // Mapper 已把像素转换为逻辑单位，这里再做逻辑画布边界检查。
        float x = point[0];
        float y = point[1];
        if (x < 0 || x > GameConfig.WINDOW_WIDTH || y < 0 || y > GameConfig.WINDOW_HEIGHT) {
            return true;
        }
        // 直接设置中心坐标，保留桌面版“飞机跟随指针”的控制语义。
        hero.setLocation(x, y);
        return true;
    }
}
