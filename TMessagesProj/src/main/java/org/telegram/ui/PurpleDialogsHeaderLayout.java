package org.telegram.ui;

import android.view.View;

import org.telegram.ui.ActionBar.ActionBarMenu;

public final class PurpleDialogsHeaderLayout {
    private PurpleDialogsHeaderLayout() {
    }

    public static float menuLeft(ActionBarMenu menu, float right) {
        if (menu == null || menu.getVisibility() != View.VISIBLE || menu.getAlpha() == 0) {
            return right;
        }
        for (int i = 0; i < menu.getChildCount(); ++i) {
            View item = menu.getChildAt(i);
            if (item.getVisibility() == View.VISIBLE && item.getAlpha() > 0 && item.getWidth() > 0) {
                right = Math.min(right, menu.getX() + item.getX());
            }
        }
        return right;
    }

    public static int titleWidth(
            int width, int left, int menuWidth, float menuTranslation,
            float titleTranslation, int rightMargin, boolean centered) {
        int rightInset = menuWidth + rightMargin
                + (int) Math.ceil(Math.max(0, -menuTranslation) + Math.max(0, titleTranslation));
        return Math.max(0, centered ? width - 2 * Math.max(left, rightInset) : width - left - rightInset);
    }

    public static void layoutBrand(
            View logo, View status, float left, float right, float statusInset, boolean hasStatus) {
        float logoWidth = logo.getMeasuredWidth();
        float statusOffset = logoWidth - statusInset;
        float width = hasStatus ? Math.max(logoWidth, statusOffset + status.getMeasuredWidth()) : logoWidth;
        float scale = brandScale(left, right, width);

        logo.setPivotX(0);
        logo.setTranslationX(left);
        logo.setScaleX(scale);
        logo.setScaleY(scale);

        status.setPivotX(0);
        status.setTranslationX(left + statusOffset * scale);
        status.setScaleX(scale);
        status.setScaleY(scale);
    }

    static float brandScale(float left, float right, float width) {
        return width > 0 ? Math.max(0, Math.min(1, (right - left) / width)) : 1;
    }
}
