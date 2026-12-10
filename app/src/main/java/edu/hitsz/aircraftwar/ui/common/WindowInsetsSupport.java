package edu.hitsz.aircraftwar.ui.common;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * S6：刘海/系统栏安全区。
 *
 * <p>真机 ALN-AL00 的 DisplayCutout 顶部 inset 是 130px。窗口开
 * {@code windowLayoutInDisplayCutoutMode=shortEdges} 后背景图可以铺到屏幕顶，
 * 但文字和按钮不能压在摄像头挖孔下面。这里把安全区 inset **叠加**到容器原有
 * padding 上，而不是替换：内容仍停在原来的视觉位置，背景 ImageView 不受影响。
 *
 * <p>为什么不用 {@code android:fitsSystemWindows}：它在部分版本会直接
 * {@code setPadding(insets)}，把 XML 里的 14dp/40dp 内边距吃掉，内容会整体上移。
 */
public final class WindowInsetsSupport {

    private WindowInsetsSupport() {
    }

    public static void applyToContent(@NonNull View content) {
        final int left = content.getPaddingLeft();
        final int top = content.getPaddingTop();
        final int right = content.getPaddingRight();
        final int bottom = content.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, windowInsets) -> {
            Insets safe = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom);
            return windowInsets;
        });
    }
}
