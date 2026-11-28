package org.telegram.messenger.purple;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LineProgressView;

public final class PurpleDeleteMineDock extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
    public static void install(AnimatedLinearLayout panel, BaseFragment fragment, int priority) {
        PurpleDeleteMineDock strip = new PurpleDeleteMineDock(panel, fragment);
        panel.addView(strip, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        panel.setPriority(strip, priority);
        panel.setDebugName(strip, "delete my messages");
    }

    private final AnimatedLinearLayout panel;
    private final BaseFragment fragment;
    private final int account;
    private final PurpleDeleteMine service;
    private final NotificationCenter notifications;
    private final Theme.ResourcesProvider theme;
    private final BackupImageView avatar;
    private final ImageView neutralIcon;
    private final AvatarDrawable placeholder;
    private final TextView title;
    private final TextView description;
    private final TextView cancel;
    private final LineProgressView progress;
    private final Runnable observer = this::refresh;
    private TLRPC.Chat avatarChat;
    private PurpleDeleteMine.Job job;

    private PurpleDeleteMineDock(AnimatedLinearLayout panel, BaseFragment fragment) {
        super(panel.getContext());
        this.panel = panel;
        this.fragment = fragment;
        account = fragment.getCurrentAccount();
        service = PurpleDeleteMine.forAccount(account);
        notifications = NotificationCenter.getInstance(account);
        theme = fragment.getResourceProvider();
        Context context = getContext();

        avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(16));
        placeholder = new AvatarDrawable(theme);
        addView(avatar, LayoutHelper.createFrameRelatively(32, 32, Gravity.START | Gravity.TOP, 9, 8, 0, 0));
        neutralIcon = new ImageView(context);
        neutralIcon.setImageResource(R.drawable.msg_delete);
        neutralIcon.setScaleType(ImageView.ScaleType.CENTER);
        addView(neutralIcon, LayoutHelper.createFrameRelatively(32, 32, Gravity.START | Gravity.TOP, 9, 8, 0, 0));

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        row.setMinimumHeight(dp(48));
        addView(row, LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                Gravity.TOP | Gravity.START, 50, 0, 8, 2));

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(0, dp(4), 0, dp(5));
        row.addView(text, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        title = new TextView(context);
        title.setTextSize(15);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setGravity(Gravity.START);
        text.addView(title);
        description = new TextView(context);
        description.setTextSize(13);
        description.setGravity(Gravity.START);
        text.addView(description);

        cancel = new TextView(context);
        cancel.setText(getString(R.string.Cancel));
        cancel.setTextSize(14);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(10), 0, dp(10), 0);
        cancel.setMinWidth(dp(64));
        cancel.setBackground(Theme.getSelectorDrawable(false));
        cancel.setOnClickListener(view -> {
            if (job != null) {
                job.cancel();
            }
        });
        row.addView(cancel, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 48));

        progress = new LineProgressView(context);
        addView(progress, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 2, Gravity.BOTTOM));
        setOnClickListener(view -> openGroup());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        service.addObserver(observer);
        notifications.addObserver(this, NotificationCenter.dialogsNeedReload);
        notifications.addObserver(this, NotificationCenter.dialogFiltersUpdated);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        service.removeObserver(observer);
        notifications.removeObserver(this, NotificationCenter.dialogsNeedReload);
        notifications.removeObserver(this, NotificationCenter.dialogFiltersUpdated);
        super.onDetachedFromWindow();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        refresh();
    }

    private boolean canShowGroup(long dialogId) {
        return (!PurpleGate.filtering(account) || MessagesController.getInstance(account).dialogs_dict.get(dialogId) != null)
                && PurpleGate.shown(account, dialogId);
    }

    private void refresh() {
        PurpleDeleteMine.Job previous = job;
        job = service.visibleJob();
        panel.setViewVisible(this, job != null);
        if (job == null) {
            // The old row can still be fading out.
            title.setText(null);
            description.setText(null);
            avatar.setVisibility(INVISIBLE);
            avatarChat = null;
            setClickable(false);
            return;
        }

        boolean showGroup = canShowGroup(job.target.dialogId);
        TLRPC.Chat chat = showGroup ? MessagesController.getInstance(account).getChat(-job.target.dialogId) : null;
        title.setText(showGroup ? job.target.title : getString(R.string.PurpleDeleteMineHidden));
        avatar.setVisibility(chat == null ? INVISIBLE : VISIBLE);
        neutralIcon.setVisibility(chat == null ? VISIBLE : INVISIBLE);
        if (chat != null && chat != avatarChat) {
            placeholder.setInfo(chat);
            avatar.setForUserOrChat(chat, placeholder);
        }
        avatarChat = chat;
        setClickable(showGroup);
        setFocusable(showGroup);

        title.setTextColor(Theme.getColor(Theme.key_inappPlayerTitle, theme));
        description.setTextColor(Theme.getColor(Theme.key_inappPlayerPerformer, theme));
        int accent = Theme.getColor(Theme.key_inappPlayerPlayPause, theme);
        cancel.setTextColor(accent);
        neutralIcon.setColorFilter(accent);
        progress.setProgressColor(accent);
        progress.setBackColor(ColorUtils.setAlphaComponent(accent, 48));

        boolean active = job.status() == PurpleDeleteMine.Status.RUNNING
                || job.status() == PurpleDeleteMine.Status.STOPPING;
        cancel.setVisibility(active ? VISIBLE : GONE);
        cancel.setEnabled(job.status() == PurpleDeleteMine.Status.RUNNING);
        cancel.setAlpha(cancel.isEnabled() ? 1f : 0.5f);
        progress.setVisibility(active ? VISIBLE : GONE);
        progress.setProgress(job.total() == 0 ? 0 : Math.min(1f, job.deleted() / (float) job.total()), previous == job);
        description.setText(statusText(job));
    }

    private static String statusText(PurpleDeleteMine.Job job) {
        switch (job.status()) {
            case RUNNING:
                return formatString(R.string.PurpleDeleteMineProgress, job.deleted(), job.total());
            case STOPPING:
                return getString(R.string.PurpleDeleteMineStopping);
            case DELETED:
                return formatString(R.string.PurpleDeleteMineDeleted, job.deleted());
            case STOPPED:
                return withRemaining(formatString(R.string.PurpleDeleteMineStopped, job.deleted(), job.total()), job);
            case FAILED:
            default:
                return withRemaining(formatString(R.string.PurpleDeleteMineFailed, job.deleted(), job.total()), job);
        }
    }

    private static String withRemaining(String status, PurpleDeleteMine.Job job) {
        String remaining = job.remaining() < 0 ? getString(R.string.PurpleDeleteMineRemainingUnknown)
                : formatString(R.string.PurpleDeleteMineRemaining, job.remaining());
        return status + " " + remaining;
    }

    private void openGroup() {
        if (job == null || !canShowGroup(job.target.dialogId)
                || fragment instanceof ChatActivity && ((ChatActivity) fragment).getDialogId() == job.target.dialogId) {
            return;
        }
        ChatActivity chat = ChatActivity.of(job.target.dialogId);
        chat.setCurrentAccount(account);
        fragment.presentFragment(chat);
    }
}
