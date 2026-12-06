package org.telegram.ui.VoiceLive;

import android.graphics.Color;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

public final class PurpleVoiceTranscriptButton extends ImageButton {
    private static final int ID = 0x70750072;
    private static final int SIZE_DP = 36;
    private static final int GAP_DP = 6;
    private int color;

    public interface Actions {
        boolean allowed();
        boolean ready();
        void send(View optionsAnchor);
    }

    private final Actions actions;

    PurpleVoiceTranscriptButton(FrameLayout parent, Actions actions) {
        super(parent.getContext());
        this.actions = actions;
        setId(ID);
        setImageResource(R.drawable.input_mic);
        setScaleType(ScaleType.CENTER);
        setColorFilter(Color.WHITE);
        setContentDescription(LocaleController.getString(R.string.PurpleSendVoiceAndText));
        setVisibility(INVISIBLE);
        setOnClickListener(v -> actions.send(null));
        setOnLongClickListener(v -> {
            actions.send(this);
            return true;
        });
        parent.addView(this, new FrameLayout.LayoutParams(
            AndroidUtilities.dp(SIZE_DP), AndroidUtilities.dp(SIZE_DP), Gravity.TOP | Gravity.LEFT));
    }

    int reserve() {
        return actions.allowed() ? AndroidUtilities.dp(SIZE_DP + GAP_DP) : 0;
    }

    void update(RectF anchor, float dx, float dy, float rightLimit, boolean before, boolean visible, int tint) {
        if (!visible || anchor.isEmpty() || !actions.allowed()) {
            setVisibility(INVISIBLE);
            return;
        }

        final int size = AndroidUtilities.dp(SIZE_DP);
        final int gap = AndroidUtilities.dp(GAP_DP);
        float left = (before ? anchor.left - gap - size : anchor.right + gap) + dx;
        float top = anchor.centerY() - size / 2f + dy;
        if (left + size > rightLimit) {
            left = rightLimit - size;
            top -= size + gap;
        }

        final boolean ready = actions.ready();
        if (color != tint) {
            color = tint;
            setBackground(Theme.createSimpleSelectorCircleDrawable(size, color, Theme.multAlpha(color, .75f)));
        }
        setTranslationX(Math.max(0, left));
        setTranslationY(Math.max(0, top));
        setEnabled(ready);
        setAlpha(ready ? 1f : .45f);
        setVisibility(VISIBLE);
    }
}
