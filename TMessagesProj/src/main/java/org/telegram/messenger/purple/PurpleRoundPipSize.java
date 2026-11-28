package org.telegram.messenger.purple;

import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;

/** Size, clips and drawing for the stock floating round video window. */
public final class PurpleRoundPipSize {
    public static final int STOCK_DP = 120;

    private final Paint progressPaint = new Paint();
    private final RectF progressBounds = new RectF();
    private PurpleRoundPipGeometry geometry;

    public static PurpleRoundPipGeometry forDisplay(Activity activity, int percent) {
        if (Build.VERSION.SDK_INT >= 30) {
            return forWindow(activity, percent);
        }
        int width = AndroidUtilities.displaySize.x;
        int height = AndroidUtilities.displaySize.y;
        int shortSide = Math.min(width, height);
        if (Build.VERSION.SDK_INT >= 28) {
            Rect visible = new Rect();
            activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
            if (!visible.isEmpty() && (visible.width() > visible.height()) == (width > height)) {
                width = Math.min(width, visible.width());
                height = Math.min(height, visible.height());
            }
        }
        return geometry(width, height, shortSide, percent);
    }

    @TargetApi(30)
    private static PurpleRoundPipGeometry forWindow(Activity activity, int percent) {
        WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
        Rect bounds = metrics.getBounds();
        Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(fitInsetsTypes());
        return geometry(bounds.width() - insets.left - insets.right,
                bounds.height() - insets.top - insets.bottom,
                Math.min(bounds.width(), bounds.height()), percent);
    }

    private static PurpleRoundPipGeometry geometry(int width, int height, int shortSide, int percent) {
        return new PurpleRoundPipGeometry(width, height, shortSide, ActionBar.getCurrentActionBarHeight(),
                AndroidUtilities.dp(10), AndroidUtilities.roundMessageSize, percent);
    }

    @TargetApi(30)
    private static int fitInsetsTypes() {
        return WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
    }

    public void fitWindowInsets(WindowManager.LayoutParams params) {
        if (Build.VERSION.SDK_INT >= 30) {
            // WindowManager positions x and y inside its inset frame. Use
            // exactly the same frame for size, drag bounds and snap positions.
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            params.setFitInsetsTypes(fitInsetsTypes());
            params.setFitInsetsIgnoringVisibility(true);
        }
    }

    public int update(Activity activity) {
        geometry = forDisplay(activity, PurpleCore.floatingRoundSizeMobilePercent());
        return geometry.windowSize;
    }

    public int maxX() {
        return geometry.maxX;
    }

    public int maxY() {
        return geometry.maxY;
    }

    public int top() {
        return geometry.top;
    }

    public float textureScale() {
        return (STOCK_DP + 2f) / STOCK_DP;
    }

    public FrameLayout.LayoutParams videoLayout() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(geometry.diameter, geometry.diameter, Gravity.TOP | Gravity.LEFT);
        params.leftMargin = geometry.padding;
        params.topMargin = geometry.padding;
        return params;
    }

    public int position(boolean horizontal, int side, float fraction) {
        return geometry.position(horizontal, side, fraction);
    }

    public float dragSlop(boolean horizontal) {
        float scale = geometry.diameter / AndroidUtilities.dpf2(STOCK_DP);
        return AndroidUtilities.getPixelsInCM(0.3f, horizontal) * (float) Math.sqrt(scale);
    }

    public void drawBackground(Canvas canvas, float alpha) {
        if (Theme.chat_roundVideoShadow == null) return;
        int opacity = (int) (alpha * 255);
        int window = geometry.windowSize;
        int shadowInset = Math.round(geometry.diameter / 120f);
        Theme.chat_roundVideoShadow.setAlpha(opacity);
        Theme.chat_roundVideoShadow.setBounds(shadowInset, 2 * shadowInset, window - shadowInset, window - shadowInset);
        Theme.chat_roundVideoShadow.draw(canvas);

        Theme.chat_docBackPaint.setColor(Theme.getColor(Theme.key_chat_inBubble));
        Theme.chat_docBackPaint.setAlpha(opacity);
        float center = window / 2f;
        canvas.drawCircle(center, center, geometry.diameter * (59.5f / 120f), Theme.chat_docBackPaint);
    }

    public void drawProgress(Canvas canvas, float progress) {
        float inset = geometry.diameter / 80f;
        progressBounds.set(inset, inset, geometry.diameter - inset, geometry.diameter - inset);
        progressPaint.set(Theme.chat_radialProgressPaint);
        progressPaint.setStrokeWidth(progressPaint.getStrokeWidth() * geometry.diameter / AndroidUtilities.dpf2(STOCK_DP));
        canvas.drawArc(progressBounds, -90, 360 * progress, false, progressPaint);
    }
}
