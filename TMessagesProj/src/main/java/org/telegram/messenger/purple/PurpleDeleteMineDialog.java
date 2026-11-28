package org.telegram.messenger.purple;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.DialogInterface;
import android.text.BidiFormatter;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.LayoutHelper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

public final class PurpleDeleteMineDialog {
    private static final int MENU_ID = 0x70750041;
    private static final int[] OPTIONS = {
            R.string.PurpleDeleteMineAll, R.string.PurpleDeleteMineDay, R.string.PurpleDeleteMineWeek,
            R.string.PurpleDeleteMineMonth, R.string.PurpleDeleteMineCustom
    };
    private static final int CUSTOM = OPTIONS.length - 1;

    public static void addMenuItem(BaseFragment fragment, ActionBarMenuItem menu, TLRPC.Chat chat) {
        if (!PurpleDeleteMine.isGroup(chat)) {
            return;
        }
        PurpleDeleteMine service = PurpleDeleteMine.forAccount(fragment.getCurrentAccount());
        PurpleDeleteMine.Target target = service.target(chat);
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
    private final ZoneId zone = ZoneId.systemDefault();
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(LocaleController.getInstance().getCurrentLocale());
    private final LocalDate today = LocalDate.now(zone);
    private final RadioColorCell[] choices = new RadioColorCell[OPTIONS.length];
    private final TextSettingsCell[] dates = new TextSettingsCell[2];

    private AlertDialog dialog;
    private AlertDialog picker;
    private LinearLayout dateRows;
    private TextView preview;
    private TextView method;
    private int selection;
    private LocalDate from;
    private LocalDate to;
    private PurpleDeleteMinePlan.Range range = PurpleDeleteMinePlan.ALL_TIME;
    private int count;
    private PurpleDeleteMine.SearchCount request;
    private int revision;
    private boolean reactions;

    private PurpleDeleteMineDialog(BaseFragment fragment, PurpleDeleteMine service, PurpleDeleteMine.Target target) {
        this.fragment = fragment;
        this.service = service;
        this.target = target;
        context = fragment.getParentActivity();
        theme = fragment.getResourceProvider();
    }

    private void show() {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < OPTIONS.length; i++) {
            int index = i;
            RadioColorCell choice = new RadioColorCell(context, theme);
            choice.setTextAndValue(getString(OPTIONS[i]), i == selection);
            choice.setBackground(Theme.getSelectorDrawable(false));
            choice.setOnClickListener(view -> select(index));
            choices[i] = choice;
            content.addView(choice, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }

        dateRows = new LinearLayout(context);
        dateRows.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < dates.length; i++) {
            boolean isFrom = i == 0;
            dates[i] = new TextSettingsCell(context, theme);
            dates[i].setBackground(Theme.getSelectorDrawable(false));
            dates[i].setOnClickListener(view -> pickDate(isFrom, false));
            dateRows.addView(dates[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }
        dateRows.setVisibility(View.GONE);
        content.addView(dateRows);

        if (target.canRemoveReactions()) {
            CheckBoxCell checkbox = new CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, theme);
            checkbox.setText(getString(R.string.PurpleDeleteMineReactions), "", false, false);
            checkbox.setBackground(Theme.getSelectorDrawable(false));
            checkbox.setOnClickListener(view -> {
                reactions = !reactions;
                checkbox.setChecked(reactions, true);
                if (count > 0) {
                    preview.setText(previewText());
                }
            });
            content.addView(checkbox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }

        preview = text(16, Theme.key_dialogTextBlack);
        method = text(13, Theme.key_dialogTextGray2);
        content.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 12, 24, 4));
        content.addView(method, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 12));
        dialog = new AlertDialog.Builder(context, theme)
                .setTitle(getString(R.string.PurpleDeleteMineTitle))
                .setView(content)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.Next), (unused, which) -> AndroidUtilities.runOnUIThread(this::confirm))
                .create();
        if (fragment.showDialog(dialog, unused -> {
            revision++;
            if (request != null) {
                request.cancel();
            }
            if (picker != null) {
                picker.dismiss();
            }
        }) != null) {
            refreshPreview();
        }
    }

    private TextView text(int size, int color) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(Theme.getColor(color, theme));
        view.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        view.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        return view;
    }

    private void select(int index) {
        selection = index;
        for (int i = 0; i < choices.length; i++) {
            choices[i].setChecked(i == index, true);
        }
        dateRows.setVisibility(index == CUSTOM ? View.VISIBLE : View.GONE);
        refreshPreview();
        if (index == CUSTOM) {
            pickDate(true, true);
        }
    }

    private void pickDate(boolean isFrom, boolean continueToEnd) {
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
                    refreshPreview();
                    if (continueToEnd) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (dialog.isShowing()) {
                                pickDate(false, false);
                            }
                        });
                    }
                }).create();
        picker.setOnDismissListener(unused -> picker = null);
        picker.show();
    }

    private void refreshPreview() {
        if (request != null) {
            request.cancel();
        }
        request = null;
        int generation = ++revision;
        count = 0;
        View next = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        next.setEnabled(false);
        next.setAlpha(0.5f);

        if (selection == CUSTOM) {
            dates[0].setTextAndValue(getString(R.string.PurpleDeleteMineFrom),
                    from == null ? getString(R.string.Set) : dateFormat.format(from), false);
            dates[1].setTextAndValue(getString(R.string.PurpleDeleteMineTo),
                    to == null ? getString(R.string.Set) : dateFormat.format(to), false);
            method.setText(getString(R.string.PurpleDeleteMineBatch));
            if (from == null || to == null || to.isBefore(from)) {
                preview.setText(getString(from != null && to != null
                        ? R.string.PurpleDeleteMineInvalidDates : R.string.PurpleDeleteMineChooseDates));
                return;
            }
            range = PurpleDeleteMinePlan.custom(from, to, zone);
        } else if (selection == 0) {
            range = PurpleDeleteMinePlan.ALL_TIME;
        } else {
            int days = selection == 1 ? 1 : selection == 2 ? 7 : 30;
            range = PurpleDeleteMinePlan.recent(ConnectionsManager.getInstance(fragment.getCurrentAccount()).getCurrentTime(), days);
        }

        method.setText(getString(target.usesFastPath(range) ? R.string.PurpleDeleteMineFast : R.string.PurpleDeleteMineBatch));
        preview.setText(getString(R.string.PurpleDeleteMineCounting));
        request = target.count(range, false, result -> {
            if (generation != revision) {
                return;
            }
            request = null;
            count = result;
            if (count > 0) {
                preview.setText(previewText());
                next.setEnabled(true);
                next.setAlpha(1f);
            } else {
                preview.setText(getString(count == 0 ? R.string.PurpleDeleteMineNoMessages : R.string.PurpleDeleteMineCountFailed));
            }
        });
    }

    private String previewText() {
        String name = BidiFormatter.getInstance(LocaleController.isRTL).unicodeWrap(target.title);
        String warning = formatString(R.string.PurpleDeleteMineWarning, count, name);
        return reactions ? warning + "\n\n" + getString(R.string.PurpleDeleteMineReactionsScope) : warning;
    }

    private void confirm() {
        if (count <= 0 || fragment.isFinished || fragment.getParentActivity() == null || !target.isCurrent()) {
            return;
        }
        boolean queued = service.willQueue();
        String message = previewText();
        if (queued) {
            message = getString(R.string.PurpleDeleteMineBusy) + "\n\n" + message;
        }
        AlertDialog confirmation = new AlertDialog.Builder(context, theme)
                .setTitle(getString(R.string.PurpleDeleteMineTitle))
                .setMessage(message)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(queued ? R.string.PurpleDeleteMineQueue : R.string.Delete), (unused, which) -> {
                    if (service.willQueue() && !queued) {
                        AndroidUtilities.runOnUIThread(this::confirm);
                    } else {
                        service.submit(target, range, count, reactions);
                    }
                }).create();
        if (fragment.showDialog(confirmation) != null) {
            confirmation.redPositive();
            confirmation.getButton(DialogInterface.BUTTON_NEGATIVE).requestFocus();
        }
    }
}
