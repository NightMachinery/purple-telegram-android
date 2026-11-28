package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.purple.PurpleCore;
import org.telegram.messenger.purple.PurpleRoundPipGeometry;
import org.telegram.messenger.purple.PurpleRoundPipSize;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;
import org.telegram.ui.Components.UItem;

import java.util.function.IntConsumer;

final class PurpleRoundPipSettings {
    static final int ROW = 0x7075050c;
    private static final int MIN = PurpleRoundPipGeometry.MIN_PERCENT;
    private static final int MAX = PurpleRoundPipGeometry.MAX_PERCENT;
    private static final int STEP = PurpleRoundPipGeometry.PERCENT_STEP;
    private static final int INTERVALS = (MAX - MIN) / STEP;

    static UItem row() {
        int percent = PurpleCore.floatingRoundSizeMobilePercent();
        return PurpleMediaSettingsRow.button(ROW, getString(R.string.PurpleRoundPipSize), percent == 0
                ? getString(R.string.PurpleRoundPipChatSize) : percentText(percent));
    }

    static void show(BaseFragment fragment, IntConsumer save) {
        Activity context = fragment.getParentActivity();
        if (context == null) return;
        int initial = PurpleCore.floatingRoundSizeMobilePercent();
        Theme.ResourcesProvider resources = fragment.getResourceProvider();

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(8), 0, dp(8), 0);
        RadioColorCell chat = radio(context, resources, R.string.PurpleRoundPipChatSize);
        RadioColorCell custom = radio(context, resources, R.string.PurpleRoundPipCustomSize);
        layout.addView(chat);
        layout.addView(custom);

        SeekBarView slider = new SeekBarView(context, resources);
        slider.setReportChanges(true);
        layout.addView(slider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 42, 16, 0, 16, 0));
        SizePreview preview = new SizePreview(context, resources);
        layout.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 110));
        TextView actual = label(context, resources, Theme.key_dialogTextBlack, 15);
        layout.addView(actual, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24));
        TextView stock = label(context, resources, Theme.key_dialogTextGray2, 14);
        stock.setText(formatString(R.string.PurpleRoundPipStockPreview, PurpleRoundPipSize.STOCK_DP));
        layout.addView(stock, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24));

        class Selection {
            boolean useCustom = initial > 0;
            int percent = initial > 0 ? initial : 60;

            void refresh(boolean animate) {
                chat.setChecked(!useCustom, animate);
                custom.setChecked(useCustom, animate);
                slider.setEnabled(useCustom);
                slider.setAlpha(useCustom ? 1f : 0.45f);
                preview.diameter = PurpleRoundPipSize.forDisplay(context, useCustom ? percent : 0).diameter;
                preview.invalidate();
                int diameterDp = Math.round(preview.diameter / AndroidUtilities.density);
                actual.setText(useCustom
                        ? formatString(R.string.PurpleRoundPipCustomPreview, percentText(percent), diameterDp)
                        : formatString(R.string.PurpleRoundPipPreview, diameterDp));
            }
        }
        Selection selection = new Selection();
        slider.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override
            public void onSeekBarDrag(boolean stop, float progress) {
                if (!selection.useCustom) return;
                selection.percent = MIN + STEP * Math.round(progress * INTERVALS);
                if (stop) slider.setProgress((selection.percent - MIN) / (float) (MAX - MIN));
                selection.refresh(false);
            }

            @Override
            public int getStepsCount() {
                return INTERVALS + 1;
            }

            @Override
            public CharSequence getContentDescription() {
                return actual.getText();
            }
        });
        slider.setProgress((selection.percent - MIN) / (float) (MAX - MIN));
        chat.setOnClickListener(view -> {
            selection.useCustom = false;
            selection.refresh(true);
        });
        custom.setOnClickListener(view -> {
            selection.useCustom = true;
            selection.refresh(true);
        });
        selection.refresh(false);
        fragment.showDialog(new AlertDialog.Builder(context, resources)
                .setTitle(getString(R.string.PurpleRoundPipSize))
                .setView(layout)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.Save), (dialog, which) -> {
                    int value = selection.useCustom ? selection.percent : 0;
                    if (value != initial) save.accept(value);
                }).create());
    }

    private static String percentText(int percent) {
        return formatString(R.string.PurpleRoundPipPercent, percent);
    }

    private static RadioColorCell radio(Context context, Theme.ResourcesProvider resources, int text) {
        RadioColorCell cell = new RadioColorCell(context, resources);
        cell.setCheckColor(Theme.getColor(Theme.key_radioBackground, resources),
                Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resources));
        cell.setTextAndValue(getString(text), false);
        cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resources),
                Theme.RIPPLE_MASK_ALL));
        return cell;
    }

    private static TextView label(Context context, Theme.ResourcesProvider resources, int color, int size) {
        TextView view = new TextView(context);
        view.setTextColor(Theme.getColor(color, resources));
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private static final class SizePreview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final DashPathEffect dashes = new DashPathEffect(new float[]{dp(3), dp(3)}, 0);
        private final Theme.ResourcesProvider resources;
        private final Activity activity;
        int diameter;

        SizePreview(Activity activity, Theme.ResourcesProvider resources) {
            super(activity);
            this.activity = activity;
            this.resources = resources;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int stock = dp(PurpleRoundPipSize.STOCK_DP);
            int largest = Math.max(stock, PurpleRoundPipSize.forDisplay(activity, MAX).diameter);
            float scale = (Math.min(getWidth(), getHeight()) - dp(12)) / (float) largest;
            if (scale <= 0) return;
            float x = getWidth() / 2f;
            float y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resources));
            paint.setAlpha(44);
            canvas.drawCircle(x, y, diameter * scale / 2f, paint);
            paint.setAlpha(255);
            paint.setStrokeWidth(dp(2));
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(x, y, diameter * scale / 2f, paint);
            paint.setStrokeWidth(dp(1));
            paint.setColor(Theme.getColor(Theme.key_dialogTextGray2, resources));
            paint.setPathEffect(dashes);
            canvas.drawCircle(x, y, stock * scale / 2f, paint);
            paint.setPathEffect(null);
        }
    }
}
