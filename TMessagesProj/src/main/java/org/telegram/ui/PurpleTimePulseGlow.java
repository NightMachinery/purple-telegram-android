package org.telegram.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.purple.PurpleTimePulseSettings;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;

import java.util.function.BooleanSupplier;

/** A drawable in the decor overlay, which draws above content and has no touch target. */
final class PurpleTimePulseGlow extends Drawable {
    private static final long BREATH_MS = 1000;
    private static final long TINT_MS = 780;

    final boolean preview;
    private final PurpleTimePulseSettings.Look look;
    private final PurpleTimePulseSettings.Appearance appearance;
    private final double peakOpacity;
    private final String label;
    private final boolean reduced;
    private final BooleanSupplier visible;
    private final long start = SystemClock.uptimeMillis();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shader[] edges = new Shader[4];
    private final Runnable nextFrame = this::invalidateSelf;
    private float depth;

    PurpleTimePulseGlow(PurpleTimePulseSettings.Look look, PurpleTimePulseSettings.Appearance appearance,
                        String label, boolean reduced, boolean preview, BooleanSupplier visible) {
        this.look = look;
        this.appearance = appearance;
        this.peakOpacity = appearance.peakOpacity(look.strength);
        this.label = label;
        this.reduced = reduced;
        this.preview = preview;
        this.visible = visible;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(AndroidUtilities.dp(13));
        text.setTextAlign(Paint.Align.CENTER);
    }

    long durationMillis() {
        return reduced ? TINT_MS : BREATH_MS * look.breaths;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        final int width = bounds.width();
        final int height = bounds.height();
        final float shortSide = Math.min(width, height);
        final float normalDepth = Math.min(AndroidUtilities.dp(76), shortSide * .22f);
        depth = Math.max(1f, Math.min(shortSide / 2f, normalDepth * (float) appearance.depthScale));
        final int rgb = look.color & 0xffffff;
        final int[] colors = {255 << 24 | rgb, 158 << 24 | rgb, 44 << 24 | rgb, rgb};
        final float[] stops = {0f, .13f, .46f, 1f};
        edges[0] = new LinearGradient(0, 0, depth, 0, colors, stops, Shader.TileMode.CLAMP);
        edges[1] = new LinearGradient(width, 0, width - depth, 0, colors, stops, Shader.TileMode.CLAMP);
        edges[2] = new LinearGradient(0, 0, 0, depth, colors, stops, Shader.TileMode.CLAMP);
        edges[3] = new LinearGradient(0, height, 0, height - depth, colors, stops, Shader.TileMode.CLAMP);
    }

    @Override
    public void draw(Canvas canvas) {
        if (!visible.getAsBoolean() || edges[0] == null) return;
        final long elapsed = Math.max(0, SystemClock.uptimeMillis() - start);
        if (elapsed >= durationMillis()) return;

        final double phase = (elapsed % BREATH_MS) / (double) BREATH_MS;
        final double ramp = Math.min(1., Math.min(phase, 1. - phase) * 2. / (1. - appearance.peakHold));
        final double breath = appearance.peakHold == 0.
                ? Math.sin(Math.PI * phase) : Math.sin(Math.PI * ramp / 2.);
        final double intensity = reduced ? 1. - elapsed / (double) TINT_MS : breath * breath;
        final int alpha = (int) (intensity * peakOpacity * 185);
        final float width = getBounds().width();
        final float height = getBounds().height();
        if (appearance.tintFraction > 0. && alpha > 0) {
            paint.setColor(look.color);
            paint.setAlpha((int) (alpha * appearance.tintFraction));
            canvas.drawRect(0, 0, width, height, paint);
        }
        paint.setColor(Color.WHITE);
        paint.setAlpha(alpha);
        paint.setShader(edges[0]);
        canvas.drawRect(0, 0, depth, height, paint);
        paint.setShader(edges[1]);
        canvas.drawRect(width - depth, 0, width, height, paint);
        paint.setShader(edges[2]);
        canvas.drawRect(0, 0, width, depth, paint);
        paint.setShader(edges[3]);
        canvas.drawRect(0, height - depth, width, height, paint);
        paint.setShader(null);
        if (appearance.rimFraction > 0. && alpha > 0) {
            final float rim = depth * (float) appearance.rimFraction;
            final float inset = rim / 2f;
            paint.setColor(look.color);
            paint.setAlpha((int) (alpha * .65));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(rim);
            canvas.drawRect(inset, inset, width - inset, height - inset, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        if (label != null && intensity > .02) {
            float center = width / 2f;
            float top = AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight()
                    + AndroidUtilities.dp(8);
            float halfWidth = text.measureText(label) / 2f + AndroidUtilities.dp(10);
            float radius = AndroidUtilities.dp(12);
            paint.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            paint.setAlpha((int) (intensity * 220));
            canvas.drawRoundRect(center - halfWidth, top, center + halfWidth,
                    top + AndroidUtilities.dp(25), radius, radius, paint);
            text.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            text.setAlpha((int) (intensity * 255));
            canvas.drawText(label, center, top + AndroidUtilities.dp(17), text);
        }
        scheduleSelf(nextFrame, SystemClock.uptimeMillis() + 16);
    }

    void stop() {
        unscheduleSelf(nextFrame);
    }

    @Override
    public void setAlpha(int alpha) {
        // The active level and elapsed animation time control the alpha.
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // Use the color from the accepted time-pulse settings.
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
