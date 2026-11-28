package org.telegram.messenger.purple;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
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

    public static PurpleRoundPipGeometry forDisplay(int percent) {
        return new PurpleRoundPipGeometry(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y,
                ActionBar.getCurrentActionBarHeight(), AndroidUtilities.dp(10), AndroidUtilities.roundMessageSize, percent);
    }

    public int update() {
        geometry = forDisplay(PurpleCore.floatingRoundSizeMobilePercent());
        return geometry.windowSize;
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
