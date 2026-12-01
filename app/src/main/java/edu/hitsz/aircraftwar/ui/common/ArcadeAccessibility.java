package edu.hitsz.aircraftwar.ui.common;

import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.RadioButton;

/** 自绘文字控件保留街机外观，同时向读屏器报告正确的操作角色。 */
public final class ArcadeAccessibility {

    private ArcadeAccessibility() {
    }

    public static void asButton(View view) {
        // 自绘 TextView 外观不变，只覆盖无障碍节点的“控件角色”，让 TalkBack 按按钮朗读。
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    public static void asSingleChoice(View view) {
        // 难度胶囊视觉上用 selected 表示选中，这里把同一状态同步给读屏语义。
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(RadioButton.class.getName());
                info.setCheckable(true);
                info.setChecked(host.isSelected());
            }
        });
    }
}
