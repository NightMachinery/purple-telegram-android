package org.telegram.messenger.purple;

/** Pixel geometry shared by the floating player and its settings preview. */
public final class PurpleRoundPipGeometry {
    public static final int MIN_PERCENT = 20;
    public static final int MAX_PERCENT = 95;
    public static final int PERCENT_STEP = 5;

    public final int diameter;
    public final int padding;
    public final int windowSize;
    public final int maxX;
    public final int maxY;
    public final int top;
    private final int margin;

    public PurpleRoundPipGeometry(int width, int height, int screenShortSide, int actionBar,
            int margin, int chatDiameter, int percent) {
        int requested = percent == 0 ? chatDiameter : Math.round(screenShortSide * percent / 100f);
        this.margin = Math.min(margin, Math.max(0, (Math.min(width, height) - 3) / 2));
        top = Math.min(actionBar, Math.max(0, height - 2 * this.margin - 3));
        int available = Math.max(1, Math.min(width, height - top) - 2 * this.margin);
        // The stock 120dp player has 3dp of shadow space on each side.
        diameter = Math.min(Math.max(1, requested), Math.max(1, available * 20 / 21));
        padding = Math.min(Math.max(1, Math.round(diameter / 40f)), (available - diameter) / 2);
        windowSize = diameter + 2 * padding;
        maxX = Math.max(0, width - windowSize);
        maxY = Math.max(0, height - windowSize);
    }

    public int position(boolean horizontal, int side, float fraction) {
        int start = (horizontal ? 0 : top) + margin;
        int end = (horizontal ? maxX : maxY) - margin;
        if (side == 0) return start;
        if (side == 1) return end;
        float clamped = Float.isNaN(fraction) ? 0f : Math.max(0f, Math.min(1f, fraction));
        return start + Math.round((end - start) * clamped);
    }

    public static float fraction(int position, int start, int end) {
        return end <= start ? 0f : Math.max(0f, Math.min(1f, (position - start) / (float) (end - start)));
    }
}
