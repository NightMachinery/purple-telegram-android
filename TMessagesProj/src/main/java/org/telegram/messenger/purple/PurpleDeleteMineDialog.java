package org.telegram.messenger.purple;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.LayoutHelper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class PurpleDeleteMineDialog {
    private static final int MENU_ID = 0x70750041;
    private static final int[] WHEN = {
            R.string.PurpleDeleteMineAll, R.string.PurpleDeleteMineDay,
            R.string.PurpleDeleteMineWeek, R.string.PurpleDeleteMineCustom
    };
    private static final int CUSTOM = WHEN.length - 1;
    private static final int[] KINDS = {
            R.string.PurpleDeleteMineText, R.string.PurpleDeleteMinePhotos,
            R.string.PurpleDeleteMineVideos, R.string.PurpleDeleteMineRounds,
            R.string.PurpleDeleteMineVoices, R.string.PurpleDeleteMineMusic,
            R.string.PurpleDeleteMineFiles, R.string.PurpleDeleteMineGifs,
            R.string.PurpleDeleteMineStickers, R.string.PurpleDeleteMinePolls,
            R.string.PurpleDeleteMineLocations, R.string.PurpleDeleteMineContacts,
            R.string.PurpleDeleteMineLinks
    };
    private static final int[] ORIGINS = {
            R.string.PurpleDeleteMineWritten, R.string.PurpleDeleteMineChannel,
            R.string.PurpleDeleteMinePerson, R.string.PurpleDeleteMineGroup
    };
    private static final int[] CAPTIONS = {
            R.string.PurpleDeleteMineAny, R.string.PurpleDeleteMineCaptioned, R.string.PurpleDeleteMineUncaptioned
    };
    private static final int[] REPLIES = {
            R.string.PurpleDeleteMineAny, R.string.PurpleDeleteMineOnlyReplies, R.string.PurpleDeleteMineNotReplies
    };
    private static final String PREFERENCES = "purple_delete_mine_rules";
    private static final long UNSET_DATE = Long.MIN_VALUE;

    public static void addMenuItem(BaseFragment fragment, ActionBarMenuItem menu, TLRPC.Chat chat) {
        if (!PurpleDeleteMine.isGroup(chat)) {
            return;
        }
        PurpleDeleteMine service = PurpleDeleteMine.forAccount(fragment.getCurrentAccount());
        long topic = fragment instanceof ChatActivity ? ((ChatActivity) fragment).getTopicId() : 0;
        if (topic < 0 || topic > Integer.MAX_VALUE) {
            return;
        }
        PurpleDeleteMine.Target target = service.target(chat, (int) topic);
        if (target == null) {
            return;
        }
        ActionBarMenuItem.Item item = menu.lazilyAddSubItem(MENU_ID, R.drawable.msg_delete, getString(R.string.PurpleDeleteMineMenu));
        item.setVisibility(View.GONE);
        item.setOnClickListener(view -> {
            menu.closeSubMenu();
            if (fragment.getParentActivity() != null && target.isCurrent()) {
                new PurpleDeleteMineDialog(fragment, service, target).show();
            }
        });
        menu.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private PurpleDeleteMine.SearchCount request;
            private int revision;
            private final NotificationCenter notifications = NotificationCenter.getInstance(fragment.getCurrentAccount());
            private final NotificationCenter.NotificationCenterDelegate observer = (id, account, args) -> {
                if (id == NotificationCenter.messageReceivedByServer) {
                    if (((Long) args[3]).longValue() == target.dialogId && !(Boolean) args[6]) {
                        refresh();
                    }
                } else {
                    long channelId = (Long) args[1];
                    if (channelId == 0L || channelId == -target.dialogId) {
                        refresh();
                    }
                }
            };

            private void refresh() {
                if (request != null) {
                    request.cancel();
                }
                int generation = ++revision;
                request = target.count(PurpleDeleteMinePlan.ALL_TIME, true, count -> {
                    if (generation == revision) {
                        request = null;
                        item.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
                    }
                });
            }

            @Override
            public void onViewAttachedToWindow(View view) {
                notifications.addObserver(observer, NotificationCenter.messageReceivedByServer);
                notifications.addObserver(observer, NotificationCenter.messagesDeleted);
                refresh();
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                notifications.removeObserver(observer, NotificationCenter.messageReceivedByServer);
                notifications.removeObserver(observer, NotificationCenter.messagesDeleted);
                revision++;
                if (request != null) {
                    request.cancel();
                }
                request = null;
            }
        });
    }

    private final BaseFragment fragment;
    private final PurpleDeleteMine service;
    private final PurpleDeleteMine.Target target;
    private final Context context;
    private final Theme.ResourcesProvider theme;
    private final SharedPreferences preferences;
    private final ZoneId zone = ZoneId.systemDefault();
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(LocaleController.getInstance().getCurrentLocale());
    private final ArrayList<Runnable> chipUpdates = new ArrayList<>();
    private final TextSettingsCell[] dates = new TextSettingsCell[2];

    private BottomSheet sheet;
    private AlertDialog picker;
    private Runnable afterSheet;
    private LinearLayout dateRows;
    private TextView summary;
    private TextView status;
    private TextView method;
    private TextView previewButton;
    private TextView deleteButton;
    private int when;
    private int content;
    private int origins;
    private PurpleDeleteMinePlan.Caption caption;
    private PurpleDeleteMinePlan.Replies replies;
    private boolean keepPinned;
    private boolean reactions;
    private LocalDate from;
    private LocalDate to;
    private PurpleDeleteMinePlan.Range range;
    private PurpleDeleteMinePlan.Rules rules;
    private PurpleDeleteMine.SearchCount request;
    private PurpleDeleteMine.PreviewUpdate update;
    private PurpleDeleteMinePreview preview;
    private boolean confirmAfterCount;
    private boolean submitted;
    private boolean reconfirm;
    private int revision;

    private PurpleDeleteMineDialog(BaseFragment fragment, PurpleDeleteMine service, PurpleDeleteMine.Target target) {
        this.fragment = fragment;
        this.service = service;
        this.target = target;
        context = fragment.getParentActivity();
        theme = fragment.getResourceProvider();
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        when = Math.min(CUSTOM, Math.max(0, preferences.getInt("when", 0)));
        content = preferences.getInt("content", 0);
        origins = preferences.getInt("origins", 0);
        caption = PurpleDeleteMinePlan.Caption.values()[Math.min(CAPTIONS.length - 1, Math.max(0, preferences.getInt("caption", 0)))];
        replies = PurpleDeleteMinePlan.Replies.values()[Math.min(REPLIES.length - 1, Math.max(0, preferences.getInt("replies", 0)))];
        keepPinned = preferences.getBoolean("keep_pinned", true);
        from = savedDate("from");
        to = savedDate("to");
        updateRules();
    }

    private LocalDate savedDate(String key) {
        long value = preferences.getLong(key, UNSET_DATE);
        return value == UNSET_DATE ? null : LocalDate.ofEpochDay(value);
    }

    private void show() {
        if (fragment.isFinished || !fragment.isLastFragment() || fragment.getParentActivity() == null || !target.isCurrent()) {
            return;
        }

        LinearLayout layout = new LinearLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                if (sheet != null && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
                    int availableHeight = MeasureSpec.getSize(heightMeasureSpec) - sheet.getStatusBarHeight();
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(Math.max(0, availableHeight), MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        layout.setOrientation(LinearLayout.VERTICAL);
        summary = text(context, theme, 16, Theme.key_dialogTextBlack);
        summary.setPadding(dp(20), dp(2), dp(20), dp(8));
        layout.addView(summary);

        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        LinearLayout facets = column();
        facets.setPadding(dp(16), 0, dp(16), dp(6));
        scroll.addView(facets);
        layout.addView(scroll, new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 1f));

        chipUpdates.clear();
        heading(facets, R.string.PurpleDeleteMineWhen);
        for (int i = 0; i < WHEN.length; i += 2) {
            LinearLayout row = chipRow(facets);
            for (int j = i; j < i + 2; j++) {
                int choice = j;
                chip(row, WHEN[j], () -> when == choice, () -> {
                    if (when != choice) {
                        when = choice;
                        changed();
                    }
                });
            }
        }
        dateRows = column();
        for (int i = 0; i < dates.length; i++) {
            boolean isFrom = i == 0;
            dates[i] = new TextSettingsCell(context, theme);
            dates[i].setBackground(Theme.getSelectorDrawable(false));
            dates[i].setOnClickListener(view -> pickDate(isFrom));
            dateRows.addView(dates[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }
        facets.addView(dateRows);

        heading(facets, R.string.PurpleDeleteMineContent);
        LinearLayout commonContent = chipRow(facets);
        chip(commonContent, R.string.PurpleDeleteMineAny, () -> content == 0, () -> {
            if (content != 0) {
                content = 0;
                changed();
            }
        });
        maskChips(commonContent, KINDS, new int[] {0, 12}, false);
        for (int[] pair : new int[][] {{1, 2}, {3, 4}, {5, 6, 7}, {8, 9}, {10, 11}}) {
            maskChips(chipRow(facets), KINDS, pair, false);
        }

        heading(facets, R.string.PurpleDeleteMineMediaCaption);
        LinearLayout captionRow = chipRow(facets);
        for (PurpleDeleteMinePlan.Caption choice : PurpleDeleteMinePlan.Caption.values()) {
            chip(captionRow, CAPTIONS[choice.ordinal()], () -> caption == choice, () -> {
                if (caption != choice) {
                    caption = choice;
                    changed();
                }
            });
        }

        heading(facets, R.string.PurpleDeleteMineOrigin);
        LinearLayout commonOrigins = chipRow(facets);
        chip(commonOrigins, R.string.PurpleDeleteMineAny, () -> origins == 0, () -> {
            if (origins != 0) {
                origins = 0;
                changed();
            }
        });
        maskChips(commonOrigins, ORIGINS, new int[] {0}, true);
        maskChips(chipRow(facets), ORIGINS, new int[] {1}, true);
        maskChips(chipRow(facets), ORIGINS, new int[] {2, 3}, true);

        heading(facets, R.string.PurpleDeleteMineReplies);
        LinearLayout replyRow = chipRow(facets);
        for (PurpleDeleteMinePlan.Replies choice : PurpleDeleteMinePlan.Replies.values()) {
            chip(replyRow, REPLIES[choice.ordinal()], () -> replies == choice, () -> {
                if (replies != choice) {
                    replies = choice;
                    changed();
                }
            });
        }

        heading(facets, R.string.PurpleDeleteMineProtect);
        checkbox(facets, R.string.PurpleDeleteMineKeepPinned, () -> keepPinned, () -> {
            keepPinned = !keepPinned;
            changed();
        });
        if (target.canRemoveReactions()) {
            checkbox(facets, R.string.PurpleDeleteMineReactions, () -> reactions, () -> reactions = !reactions);
        }

        status = text(context, theme, 14, Theme.key_dialogTextGray2);
        method = text(context, theme, 13, Theme.key_dialogTextGray2);
        layout.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 2, 20, 2));
        layout.addView(method, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 6));

        LinearLayout actions = new LinearLayout(context);
        actions.setPadding(dp(12), 0, dp(12), dp(4));
        previewButton = button(context, theme, R.string.PurpleDeleteMinePreview, false);
        deleteButton = button(context, theme, R.string.PurpleDeleteMineDelete, true);
        previewButton.setOnClickListener(view -> openPreview());
        deleteButton.setOnClickListener(view -> deleteFromSheet());
        addHorizontal(actions, previewButton, new LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1.3f));
        addHorizontal(actions, deleteButton, new LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1f));
        layout.addView(actions);

        sheet = new BottomSheet.Builder(context, false, theme)
                .setTitle(getString(R.string.PurpleDeleteMineTitle), true)
                .setCustomView(layout)
                .create();
        if (fragment.showDialog(sheet, unused -> sheetDismissed()) != null) {
            updateControls();
        } else {
            sheetDismissed();
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void heading(LinearLayout parent, int label) {
        HeaderCell header = new HeaderCell(context, theme);
        header.setText(getString(label));
        parent.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private LinearLayout chipRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(context);
        parent.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 1, 0, 1));
        return row;
    }

    private void maskChips(LinearLayout row, int[] labels, int[] indices, boolean origin) {
        for (int index : indices) {
            int bit = 1 << index;
            chip(row, labels[index], () -> ((origin ? origins : content) & bit) != 0, () -> {
                if (origin) {
                    origins ^= bit;
                } else {
                    content ^= bit;
                }
                changed();
            });
        }
    }

    private void chip(LinearLayout row, int label, BooleanSupplier active, Runnable click) {
        TextView chip = text(context, theme, 13, Theme.key_dialogTextBlack);
        chip.setGravity(Gravity.CENTER);
        chip.setText(getString(label));
        chip.setMinHeight(dp(42));
        chip.setPadding(dp(5), dp(4), dp(5), dp(4));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1f);
        params.setMarginStart(dp(3));
        params.setMarginEnd(dp(3));
        addHorizontal(row, chip, params);
        chip.setOnClickListener(view -> click.run());
        chipUpdates.add(() -> {
            boolean selected = active.getAsBoolean();
            int accent = Theme.getColor(Theme.key_dialogTextBlue2, theme);
            int fill = selected ? ColorUtils.setAlphaComponent(accent, 38) : Theme.getColor(Theme.key_windowBackgroundGray, theme);
            chip.setTextColor(selected ? accent : Theme.getColor(Theme.key_dialogTextBlack, theme));
            chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(14), fill, ColorUtils.setAlphaComponent(accent, 58)));
            chip.setSelected(selected);
        });
    }

    private static void addHorizontal(LinearLayout row, View item, LinearLayout.LayoutParams params) {
        // Telegram mirrors its UI manually with platform RTL support disabled.
        row.addView(item, LocaleController.isRTL ? 0 : row.getChildCount(), params);
    }

    private void checkbox(LinearLayout parent, int label, BooleanSupplier checked, Runnable toggle) {
        CheckBoxCell cell = new CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, theme);
        cell.setText(getString(label), "", checked.getAsBoolean(), false);
        cell.setBackground(Theme.getSelectorDrawable(false));
        cell.setOnClickListener(view -> {
            toggle.run();
            cell.setChecked(checked.getAsBoolean(), true);
        });
        parent.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
    }

    static TextView text(Context context, Theme.ResourcesProvider theme, int size, int color) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(Theme.getColor(color, theme));
        view.setTextDirection(LocaleController.isRTL ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        view.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        return view;
    }

    static TextView button(Context context, Theme.ResourcesProvider theme, int label, boolean destructive) {
        TextView view = text(context, theme, 15, destructive ? Theme.key_text_RedBold : Theme.key_dialogTextBlue2);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(6), dp(4), dp(6), dp(4));
        view.setTypeface(AndroidUtilities.bold());
        view.setText(getString(label));
        view.setBackground(Theme.getSelectorDrawable(false));
        return view;
    }

    private void pickDate(boolean isFrom) {
        LocalDate today = LocalDate.now(zone);
        LocalDate selected = isFrom ? from : to;
        if (selected == null) {
            selected = from == null ? today : from;
        }
        int year = today.getYear();
        picker = AlertsCreator.createDatePickerDialog(context, 2013 - year, 0, selected.getYear() - year,
                selected.getDayOfMonth(), selected.getMonthValue() - 1, selected.getYear(),
                getString(isFrom ? R.string.PurpleDeleteMineFrom : R.string.PurpleDeleteMineTo), false,
                (y, m, d) -> {
                    LocalDate date = LocalDate.of(y, m + 1, 1);
                    date = date.withDayOfMonth(Math.min(d, date.lengthOfMonth()));
                    if (isFrom) {
                        from = date;
                    } else {
                        to = date;
                    }
                    changed();
                }).create();
        picker.setOnDismissListener(unused -> picker = null);
        picker.show();
    }

    private void updateRules() {
        rules = new PurpleDeleteMinePlan.Rules(content, origins, caption, replies, keepPinned);
        if (when == CUSTOM) {
            range = from != null && to != null && !to.isBefore(from) ? PurpleDeleteMinePlan.custom(from, to, zone) : null;
        } else if (when == 0) {
            range = PurpleDeleteMinePlan.ALL_TIME;
        } else {
            range = PurpleDeleteMinePlan.recent(fragment.getConnectionsManager().getCurrentTime(), when == 1 ? 1 : 7);
        }
    }

    private void changed() {
        stopSearch();
        update = null;
        updateRules();
        preferences.edit().putInt("when", when).putInt("content", content).putInt("origins", origins)
                .putInt("caption", caption.ordinal()).putInt("replies", replies.ordinal()).putBoolean("keep_pinned", keepPinned)
                .putLong("from", from == null ? UNSET_DATE : from.toEpochDay())
                .putLong("to", to == null ? UNSET_DATE : to.toEpochDay()).apply();
        updateControls();
    }

    private String summaryText() {
        ArrayList<String> facets = new ArrayList<>();
        summarizeMask(facets, rules.content, KINDS);
        if (rules.caption != PurpleDeleteMinePlan.Caption.ANY) {
            facets.add(getString(rules.caption == PurpleDeleteMinePlan.Caption.WITH
                    ? R.string.PurpleDeleteMineCaptionedMedia : R.string.PurpleDeleteMineUncaptionedMedia));
        }
        summarizeMask(facets, rules.origins, ORIGINS);
        if (when == CUSTOM && range != null) {
            facets.add(formatString(R.string.PurpleDeleteMineDateSummary, dateFormat.format(from), dateFormat.format(to)));
        } else if (when != 0) {
            facets.add(getString(WHEN[when]));
        }
        if (rules.replies != PurpleDeleteMinePlan.Replies.ANY) {
            facets.add(getString(REPLIES[rules.replies.ordinal()]));
        }
        if (rules.keepPinned) {
            facets.add(getString(R.string.PurpleDeleteMinePinnedKept));
        }
        return facets.isEmpty() ? getString(R.string.PurpleDeleteMineAllMine) : TextUtils.join(" · ", facets);
    }

    private static void summarizeMask(List<String> facets, int mask, int[] labels) {
        ArrayList<String> choices = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            if ((mask & (1 << i)) != 0) {
                choices.add(getString(labels[i]));
            }
        }
        if (!choices.isEmpty()) {
            facets.add(TextUtils.join(", ", choices));
        }
    }

    static String deleteLabel(PurpleDeleteMine.PreviewUpdate update) {
        return ready(update) ? formatString(R.string.PurpleDeleteMineDeleteCount, update.count)
                : getString(R.string.PurpleDeleteMineDelete);
    }

    static boolean ready(PurpleDeleteMine.PreviewUpdate update) {
        return update != null && update.finished && update.count > 0;
    }

    private void updateControls() {
        if (sheet == null) {
            return;
        }
        for (Runnable refresh : chipUpdates) {
            refresh.run();
        }
        summary.setText(summaryText());
        dateRows.setVisibility(when == CUSTOM ? View.VISIBLE : View.GONE);
        if (when == CUSTOM) {
            dates[0].setTextAndValue(getString(R.string.PurpleDeleteMineFrom),
                    from == null ? getString(R.string.Set) : dateFormat.format(from), false);
            dates[1].setTextAndValue(getString(R.string.PurpleDeleteMineTo),
                    to == null ? getString(R.string.Set) : dateFormat.format(to), false);
        }
        method.setText(getString(range != null && target.usesFastPath(range, rules)
                ? R.string.PurpleDeleteMineFast : R.string.PurpleDeleteMineBatch));
        String message = "";
        if (range == null) {
            message = getString(from != null && to != null ? R.string.PurpleDeleteMineInvalidDates : R.string.PurpleDeleteMineChooseDates);
        } else if (update != null) {
            message = update.finished ? resultText(update)
                    : formatString(R.string.PurpleDeleteMineCountingSoFar, update.count);
        } else if (request != null) {
            message = getString(R.string.PurpleDeleteMineCounting);
        }
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        enable(previewButton, range != null);
        enable(deleteButton, range != null && !confirmAfterCount && (update == null || !update.finished || update.count != 0));
        deleteButton.setText(deleteLabel(update));
    }

    static String resultText(PurpleDeleteMine.PreviewUpdate update) {
        if (update.count < 0) {
            return getString(R.string.PurpleDeleteMineCountFailed);
        }
        if (update.count == 0) {
            return getString(R.string.PurpleDeleteMineNoMessages);
        }
        return LocaleController.formatPluralString("PurpleDeleteMineMatches", update.count);
    }

    static void enable(TextView button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.5f);
    }

    private void startSearch() {
        if (request != null || update != null && update.finished && update.count >= 0) {
            return;
        }
        update = null;
        int generation = ++revision;
        request = target.preview(range, rules, page -> {
            if (generation != revision) {
                return;
            }
            update = page;
            if (page.finished) {
                request = null;
            }
            if (preview != null) {
                preview.update(page);
            }
            if (page.finished && confirmAfterCount) {
                confirmAfterCount = false;
                if (ready(page) && sheet != null) {
                    leaveSheet(() -> confirm(fragment));
                }
            }
            updateControls();
        });
        updateControls();
    }

    private void stopSearch() {
        revision++;
        confirmAfterCount = false;
        if (request != null) {
            request.cancel();
            request = null;
        }
    }

    private void sheetDismissed() {
        sheet = null;
        if (picker != null) {
            picker.dismiss();
        }
        Runnable next = afterSheet;
        afterSheet = null;
        if (next == null) {
            stopSearch();
        } else {
            AndroidUtilities.runOnUIThread(next);
        }
    }

    private void leaveSheet(Runnable next) {
        afterSheet = next;
        sheet.dismiss();
    }

    private void deleteFromSheet() {
        if (ready(update)) {
            leaveSheet(() -> confirm(fragment));
        } else {
            confirmAfterCount = true;
            startSearch();
        }
    }

    private void openPreview() {
        confirmAfterCount = false;
        leaveSheet(() -> {
            if (!target.isCurrent() || fragment.isFinished) {
                stopSearch();
                return;
            }
            PurpleDeleteMinePreview screen = new PurpleDeleteMinePreview(fragment.getCurrentAccount(), theme, target,
                    summaryText(), this::confirm, this::previewClosed, this::startSearch);
            preview = screen;
            if (fragment.presentFragment(screen)) {
                if (update != null) {
                    screen.update(update);
                }
                startSearch();
            } else {
                preview = null;
                stopSearch();
                show();
            }
        });
    }

    private void previewClosed() {
        preview = null;
        if (!submitted) {
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.isLastFragment() && !fragment.isFinished) {
                    show();
                } else {
                    stopSearch();
                }
            });
        }
    }

    private void confirm(BaseFragment host) {
        if (!ready(update) || host.isFinished || !host.isLastFragment() || host.getParentActivity() == null || !target.isCurrent()) {
            return;
        }
        int count = update.count;
        int newestId = update.newestId;
        boolean queued = service.willQueue();
        boolean removeReactions = reactions && target.canRemoveReactions();
        String name = BidiFormatter.getInstance(LocaleController.isRTL).unicodeWrap(target.title);
        String message = summaryText() + "\n\n" + formatString(R.string.PurpleDeleteMineWarning, count, name);
        if (removeReactions) {
            message += "\n\n" + getString(R.string.PurpleDeleteMineReactionsScope);
        }
        if (queued) {
            message = getString(R.string.PurpleDeleteMineBusy) + "\n\n" + message;
        }
        AlertDialog confirmation = new AlertDialog.Builder(context, theme)
                .setTitle(getString(R.string.PurpleDeleteMineTitle))
                .setMessage(message)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(queued ? R.string.PurpleDeleteMineQueue : R.string.Delete), (unused, which) -> {
                    if (!queued && service.willQueue()) {
                        reconfirm = true;
                        return;
                    }
                    submitted = true;
                    service.submit(target, range, rules, newestId, count, removeReactions);
                    if (host == preview) {
                        host.finishFragment();
                    }
                }).create();
        if (host.showDialog(confirmation, unused -> {
            if (reconfirm) {
                reconfirm = false;
                AndroidUtilities.runOnUIThread(() -> confirm(host));
            } else if (!submitted && host == fragment) {
                AndroidUtilities.runOnUIThread(this::show);
            }
        }) != null) {
            confirmation.redPositive();
            confirmation.getButton(DialogInterface.BUTTON_NEGATIVE).requestFocus();
        }
    }
}
