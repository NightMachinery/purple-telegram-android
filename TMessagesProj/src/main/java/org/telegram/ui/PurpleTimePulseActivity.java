package org.telegram.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.text.InputType;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.purple.PurpleAccountOwner;
import org.telegram.messenger.purple.PurpleTimePulseSettings;
import org.telegram.messenger.purple.PurpleWriter;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

/** App-wide settings and a preview of each configured pulse. */
public final class PurpleTimePulseActivity extends UniversalFragment {
    static final int ENTRY = 0x70751700;
    private static final int ENABLED = ENTRY + 1;
    private static final int LABEL = ENTRY + 2;
    private static final int INTERVAL = ENTRY + 3;
    private static final int IDLE = ENTRY + 4;
    private static final int RESET = ENTRY + 5;
    private static final int GENTLE = ENTRY + 6;
    private static final int STRONGER = ENTRY + 7;
    private static final int VERY_STRONG = ENTRY + 8;
    private static final int EDIT_SETTINGS = ENTRY + 9;
    private static final int BOLDNESS = ENTRY + 10;
    private static final String TABLE = "time_pulse";

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.PurpleTimePulse);
    }

    @Override
    public void onPause() {
        PurpleWriterUI.retire(this);
        super.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        rebuild();
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final PurpleTimePulseSettings state = PurpleTimePulseSettings.current();
        addCheck(items, ENABLED, R.string.PurpleTimePulseEnabled, state.enabled);
        items.add(PurpleMediaSettingsRow.button(BOLDNESS, getString(R.string.PurpleTimePulseBoldness),
                boldnessLabel(state.boldness)));
        addDuration(items, INTERVAL, R.string.PurpleTimePulseInterval, state.intervalSeconds);
        addDuration(items, IDLE, R.string.PurpleTimePulseIdle, state.idleAfterSeconds);
        addDuration(items, RESET, R.string.PurpleTimePulseReset, state.resetAfterSeconds);
        addCheck(items, LABEL, R.string.PurpleTimePulseLabel, state.label);

        items.add(UItem.asHeader(getString(R.string.PurpleTimePulsePreview)));
        items.add(UItem.asButton(GENTLE, getString(R.string.PurpleTimePulseGentle)));
        items.add(UItem.asButton(STRONGER, getString(R.string.PurpleTimePulseStronger)));
        items.add(UItem.asButton(VERY_STRONG, getString(R.string.PurpleTimePulseVeryStrong)));
        items.add(UItem.asButton(EDIT_SETTINGS, getString(R.string.PurpleTimePulseEditPattern)));
    }

    private static void addCheck(ArrayList<UItem> items, int id, int title, boolean value) {
        final UItem item = UItem.asCheck(id, getString(title));
        item.checked = value;
        items.add(item);
    }

    private static void addDuration(ArrayList<UItem> items, int id, int title, int seconds) {
        final String value = seconds % 60 == 0
                ? formatString(R.string.PurpleTimePulseMinutes, seconds / 60)
                : formatString(R.string.PurpleTimePulseSeconds, seconds);
        items.add(PurpleMediaSettingsRow.button(id, getString(title), value));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final PurpleTimePulseSettings state = PurpleTimePulseSettings.current();
        switch (item.id) {
        case ENABLED:
        case LABEL: {
            final PurpleWriter.Session writer = PurpleWriterUI.captureOrExplain(this, true, this::rebuild);
            if (writer != null) {
                finishWrite(PurpleWriter.setTableBool(writer, TABLE,
                        item.id == ENABLED ? "enabled_p" : "label_p", !item.checked, "time pulse switch"));
            }
            break;
        }
        case BOLDNESS:
            chooseBoldness();
            break;
        case INTERVAL:
            editDuration(R.string.PurpleTimePulseInterval, "interval", state.intervalSeconds);
            break;
        case IDLE:
            editDuration(R.string.PurpleTimePulseIdle, "idle_after", state.idleAfterSeconds);
            break;
        case RESET:
            editDuration(R.string.PurpleTimePulseReset, "reset_after", state.resetAfterSeconds);
            break;
        case GENTLE:
        case STRONGER:
        case VERY_STRONG:
            PurpleTimePulse.preview(getParentActivity(), PurpleTimePulseSettings.Level.values()[item.id - GENTLE]);
            break;
        case EDIT_SETTINGS:
            if (PurpleAccountOwner.legacyEditorAllowed(currentAccount)) {
                presentFragment(new PurpleSettingsEditorActivity(currentAccount, false));
            } else {
                finishWrite(getString(R.string.PurpleAccountWriteHeld));
            }
            break;
        default:
            break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private static String boldnessLabel(PurpleTimePulseSettings.Boldness boldness) {
        switch (boldness) {
        case SUBTLE: return getString(R.string.PurpleTimePulseSubtle);
        case NORMAL: return getString(R.string.PurpleTimePulseNormal);
        case INTENSE: return getString(R.string.PurpleTimePulseIntense);
        default: return getString(R.string.PurpleTimePulseBold);
        }
    }

    private void chooseBoldness() {
        final Activity activity = getParentActivity();
        if (activity == null) return;
        final PurpleWriter.Session writer = PurpleWriterUI.captureOrExplain(this, true, this::rebuild);
        if (writer == null) return;

        final PurpleTimePulseSettings.Boldness[] options = PurpleTimePulseSettings.Boldness.values();
        final CharSequence[] labels = new CharSequence[options.length];
        for (int i = 0; i < options.length; ++i) {
            labels[i] = boldnessLabel(options[i]);
        }
        final AlertDialog dialog = new AlertDialog.Builder(activity, getResourceProvider())
                .setTitle(getString(R.string.PurpleTimePulseBoldness))
                .setItems(labels, (unused, which) -> finishWrite(PurpleWriter.setTableString(
                        writer, TABLE, "boldness", options[which].settingValue, "time pulse boldness")))
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        PurpleWriterUI.show(this, dialog, writer);
    }

    private void editDuration(int title, String key, int seconds) {
        final Activity activity = getParentActivity();
        if (activity == null) return;
        final PurpleWriter.Session writer = PurpleWriterUI.captureOrExplain(this, true, this::rebuild);
        if (writer == null) return;

        final EditTextBoldCursor field = new EditTextBoldCursor(activity);
        field.setSingleLine();
        field.setTextSize(16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setPadding(AndroidUtilities.dp(20), 0, AndroidUtilities.dp(20), 0);
        field.setText(Integer.toString(seconds));
        field.selectAll();

        final AlertDialog dialog = new AlertDialog.Builder(activity, getResourceProvider())
                .setTitle(getString(title))
                .setMessage(getString(R.string.PurpleTimePulseDurationHint))
                .setView(field)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.Save), (unused, which) -> {
                    try {
                        int value = Integer.parseInt(field.getText().toString().trim());
                        if (value <= 0) throw new NumberFormatException();
                        final String duration = value % 60 == 0 ? (value / 60) + "m" : value + "s";
                        finishWrite(PurpleWriter.setTableString(writer, TABLE, key, duration, "time pulse duration"));
                    } catch (NumberFormatException e) {
                        finishWrite(getString(R.string.PurpleTimePulseDurationHint));
                    }
                }).create();
        PurpleWriterUI.show(this, dialog, writer);
    }

    private void rebuild() {
        if (listView != null) listView.adapter.update(true);
    }

    private void finishWrite(String error) {
        if (error != null && !PurpleWriterUI.explainHeld(this, error, this::rebuild)
                && BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this).createErrorBulletin(formatString(R.string.PurpleWriteFailed, error)).show();
        }
        rebuild();
    }
}
