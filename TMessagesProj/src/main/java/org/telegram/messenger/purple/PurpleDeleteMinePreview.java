package org.telegram.messenger.purple;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Forum.ForumUtilities;
import org.telegram.ui.Components.RecyclerListView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class PurpleDeleteMinePreview extends BaseFragment {
    private final Theme.ResourcesProvider theme;
    private final PurpleDeleteMine.Target target;
    private final String summary;
    private final Consumer<BaseFragment> confirm;
    private final Runnable closed;
    private final Runnable retry;
    private final DateTimeFormatter dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(LocaleController.getInstance().getCurrentLocale()).withZone(ZoneId.systemDefault());

    private PurpleDeleteMine.PreviewUpdate update;
    private List<PurpleDeleteMine.PreviewItem> items = Collections.emptyList();
    private TextView status;
    private TextView delete;
    private TextView retryButton;
    private Rows rows;

    PurpleDeleteMinePreview(int account, Theme.ResourcesProvider theme, PurpleDeleteMine.Target target, String summary,
                            Consumer<BaseFragment> confirm, Runnable closed, Runnable retry) {
        setCurrentAccount(account);
        this.theme = theme;
        this.target = target;
        this.summary = summary;
        this.confirm = confirm;
        this.closed = closed;
        this.retry = retry;
    }

    @Override
    public Theme.ResourcesProvider getResourceProvider() {
        return theme;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(getString(R.string.PurpleDeleteMinePreview));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        LinearLayout layout = new LinearLayout(context);
        layout.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));

        TextView scope = PurpleDeleteMineDialog.text(context, theme, 16, Theme.key_windowBackgroundWhiteBlackText);
        scope.setPadding(dp(20), dp(16), dp(20), dp(4));
        scope.setText(summary);
        layout.addView(scope);
        status = PurpleDeleteMineDialog.text(context, theme, 14, Theme.key_windowBackgroundWhiteGrayText2);
        status.setPadding(dp(20), 0, dp(20), dp(12));
        layout.addView(status);

        RecyclerListView list = new RecyclerListView(context, theme);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(rows = new Rows());
        list.setOnItemClickListener((view, position) -> {
            if (position >= 0 && position < items.size()) {
                open(items.get(position));
            }
        });
        layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        retryButton = PurpleDeleteMineDialog.button(context, theme, R.string.PurpleDeleteMineRetry, false);
        retryButton.setOnClickListener(view -> {
            update(null);
            retry.run();
        });
        layout.addView(retryButton);
        delete = PurpleDeleteMineDialog.button(context, theme, R.string.PurpleDeleteMineDelete, true);
        delete.setOnClickListener(view -> confirm.accept(this));
        layout.addView(delete);
        refreshStatus();

        fragmentView = layout;
        return layout;
    }

    void update(PurpleDeleteMine.PreviewUpdate update) {
        int previous = items.size();
        this.update = update;
        items = update == null ? Collections.emptyList() : update.items;
        if (rows != null && items.size() != previous) {
            if (items.size() > previous) {
                rows.notifyItemRangeInserted(previous, items.size() - previous);
            } else {
                rows.notifyItemRangeRemoved(items.size(), previous - items.size());
            }
        }
        refreshStatus();
    }

    private void refreshStatus() {
        if (status == null) {
            return;
        }
        if (update == null) {
            status.setText(getString(R.string.PurpleDeleteMineCounting));
        } else if (!update.finished) {
            status.setText(formatString(R.string.PurpleDeleteMinePreviewCounting, items.size(), update.count));
        } else if (update.count <= PurpleDeleteMinePlan.PREVIEW_LIMIT) {
            status.setText(PurpleDeleteMineDialog.resultText(update));
        } else {
            status.setText(formatString(R.string.PurpleDeleteMinePreviewTotal, items.size(), update.count));
        }
        retryButton.setVisibility(update != null && update.finished && update.count < 0 ? View.VISIBLE : View.GONE);
        delete.setText(PurpleDeleteMineDialog.deleteLabel(update));
        PurpleDeleteMineDialog.enable(delete, PurpleDeleteMineDialog.ready(update));
    }

    private void open(PurpleDeleteMine.PreviewItem item) {
        if (!target.isCurrent()) {
            return;
        }
        long chatId = -target.dialogId;
        TLRPC.Chat chat = getMessagesController().getChat(chatId);
        Bundle args = new Bundle();
        args.putBoolean("need_remove_previous_same_chat_activity", false);
        ChatActivity destination;
        if (ChatObject.isForum(chat)) {
            int topicId = target.topicId != 0 ? target.topicId : item.topicId;
            TLRPC.TL_forumTopic topic = getMessagesController().getTopicsController().findTopic(chatId, topicId);
            destination = ForumUtilities.getChatActivityForTopic(this, chatId, topic, item.id, args);
        } else {
            args.putLong("chat_id", chatId);
            args.putInt("message_id", item.id);
            destination = new ChatActivity(args);
        }
        if (destination == null || !presentFragment(new INavigationLayout.NavigationParams(destination)
                .setCheckPresentFromDelegate(false))) {
            status.setText(getString(R.string.PurpleDeleteMineOpenFailed));
        }
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        closed.run();
    }

    private final class Rows extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            TextDetailCell cell = new TextDetailCell(parent.getContext(), theme, false, false);
            cell.textView.setEllipsize(TextUtils.TruncateAt.END);
            cell.valueTextView.setEllipsize(TextUtils.TruncateAt.END);
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            PurpleDeleteMine.PreviewItem item = items.get(position);
            TextDetailCell cell = (TextDetailCell) holder.itemView;
            String kind = getString(kindLabel(item.kind));
            String title = TextUtils.isEmpty(item.text) ? kind : singleLine(item.text);
            if (TextUtils.isEmpty(item.text) && item.kind == PurpleDeleteMinePlan.Kind.VOICE && item.duration > 0) {
                title = formatString(R.string.PurpleDeleteMineVoiceDuration, item.duration / 60, item.duration % 60);
            }

            String detail = dateTime.format(Instant.ofEpochSecond(item.date));
            if (item.origin != PurpleDeleteMinePlan.Origin.WRITTEN) {
                detail += " · " + forwardSource(item);
            }
            Drawable icon = ContextCompat.getDrawable(cell.getContext(),
                    item.album ? R.drawable.filled_add_album : kindIcon(item.kind));
            if (icon != null) {
                icon = icon.mutate();
                icon.setTint(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon));
            }
            cell.setImage(icon, kind);
            cell.getImageView().setFocusable(false);
            cell.getImageView().setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.setTextAndValue(title, detail, position < items.size() - 1);
            cell.setContentDescription(title + ", " + kind + ", " + detail);
        }
    }

    private static String singleLine(String text) {
        return text.replace('\n', ' ').replace('\r', ' ');
    }

    private static String forwardSource(PurpleDeleteMine.PreviewItem item) {
        String name = BidiFormatter.getInstance(LocaleController.isRTL).unicodeWrap(item.forwardName == null ? "" : item.forwardName);
        if (TextUtils.isEmpty(name)) {
            return getString(R.string.PurpleDeleteMineForwarded);
        }
        switch (item.origin) {
            case CHANNEL: return formatString(R.string.PurpleDeleteMineFromChannel, name);
            case GROUP: return formatString(R.string.PurpleDeleteMineFromGroup, name);
            default: return formatString(R.string.PurpleDeleteMineForwardedFrom, name);
        }
    }

    private static int kindLabel(PurpleDeleteMinePlan.Kind kind) {
        if (kind == null) {
            return R.string.PurpleDeleteMineMessage;
        }
        switch (kind) {
            case TEXT: return R.string.PurpleDeleteMineMessage;
            case PHOTO: return R.string.PurpleDeleteMinePhoto;
            case VIDEO: return R.string.PurpleDeleteMineVideo;
            case ROUND: return R.string.PurpleDeleteMineRound;
            case VOICE: return R.string.PurpleDeleteMineVoice;
            case MUSIC: return R.string.PurpleDeleteMineMusic;
            case FILE: return R.string.PurpleDeleteMineFile;
            case GIF: return R.string.PurpleDeleteMineGif;
            case STICKER: return R.string.PurpleDeleteMineSticker;
            case POLL: return R.string.PurpleDeleteMinePoll;
            case LOCATION: return R.string.PurpleDeleteMineLocation;
            case CONTACT: return R.string.PurpleDeleteMineContact;
            case LINK: return R.string.PurpleDeleteMineLink;
            default: return R.string.PurpleDeleteMineMessage;
        }
    }

    private static int kindIcon(PurpleDeleteMinePlan.Kind kind) {
        if (kind == null) {
            return R.drawable.msg_text_outlined;
        }
        switch (kind) {
            case PHOTO: return R.drawable.msg_gallery;
            case VIDEO: case ROUND: return R.drawable.msg_video;
            case VOICE: return R.drawable.menu_feature_voice;
            case MUSIC: return R.drawable.msg_played;
            case FILE: return R.drawable.msg_sendfile;
            case GIF: return R.drawable.msg_gif;
            case STICKER: return R.drawable.msg_sticker;
            case POLL: return R.drawable.filled_chatlist_poll;
            case LOCATION: return R.drawable.msg_location;
            case CONTACT: return R.drawable.msg_contact;
            case LINK: return R.drawable.msg_link;
            default: return R.drawable.msg_text_outlined;
        }
    }
}
