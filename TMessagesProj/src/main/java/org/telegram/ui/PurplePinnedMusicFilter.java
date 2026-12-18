package org.telegram.ui;

import android.widget.FrameLayout;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.purple.PurpleAccountFiles;
import org.telegram.messenger.purple.PurplePinnedSongs;
import org.telegram.messenger.purple.PurpleRpcRequests;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AudioPlayerAlert;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;

import java.util.ArrayList;

public final class PurplePinnedMusicFilter {
    private final MediaController player;
    private long dialog, topic, merged;
    private ArrayList<MessageObject> original;
    private Search pending;

    public PurplePinnedMusicFilter(MediaController player) {
        this.player = player;
    }

    public void scope(long dialog, long topic, long merged) {
        this.dialog = dialog;
        this.topic = topic;
        this.merged = topic == 0 ? merged : 0;
    }

    public boolean active() {
        return original != null;
    }

    public boolean outside() {
        return active() && !player.getPlaylist().contains(player.getPlayingMessageObject());
    }

    public boolean enter(boolean next) {
        if (!outside()) return false;
        player.playMessageAtIndex(PurplePinnedSongs.entry(player.getPlaylist().size(), next, SharedConfig.playOrderReversed));
        return true;
    }

    public void clear() {
        if (pending != null) dismiss(pending.sheet);
        original = null;
        dialog = topic = merged = 0;
    }

    public void dismiss(AudioPlayerAlert sheet) {
        if (pending != null && pending.sheet == sheet) {
            int token = pending.token;
            pending = null;
            PurpleRpcRequests.cancel(token);
        }
    }

    public void menu(ItemOptions menu, MessageObject song, AudioPlayerAlert sheet, Runnable update) {
        if (song.getDialogId() != dialog && song.getDialogId() != merged) return;
        if (!song.isMusic() || song.scheduled || song.getId() <= 0 || dialog == 0
                || DialogObject.isEncryptedDialog(dialog) || player.currentPlaylistIsGlobalSearch()) return;
        int title = active() ? R.string.PurpleMusicShowAll : pending != null
                ? R.string.Cancel : R.string.PurpleMusicOnlyPinned;
        menu.add(active() ? R.drawable.msg_unpin : R.drawable.msg_pin, LocaleController.getString(title), () -> {
            if (sheet.isDismissed() || player.getPlayingMessageObject() != song) return;
            if (pending != null) {
                dismiss(sheet);
            } else if (active()) {
                ArrayList<MessageObject> restored = original;
                original = null;
                PurplePinnedSongs.restore(restored, song);
                player.purpleReplaceMusic(restored);
                update.run();
            } else {
                PurpleAccountFiles.Identity owner = PurpleAccountFiles.capture(song.currentAccount);
                if (owner == null) return;
                pending = new Search(owner, sheet, update);
                pending.notice(R.string.PurplePinnedMusicBarSearching);
                pending.page(dialog, 0);
            }
        });
    }

    private final class Search {
        final PurpleAccountFiles.Identity owner;
        final AudioPlayerAlert sheet;
        final Runnable update;
        final PurplePinnedSongs pins = new PurplePinnedSongs();
        int token;

        Search(PurpleAccountFiles.Identity owner, AudioPlayerAlert sheet, Runnable update) {
            this.owner = owner;
            this.sheet = sheet;
            this.update = update;
        }

        boolean current() {
            return pending == this && !sheet.isDismissed() && owner.current()
                    && UserConfig.selectedAccount == owner.slot;
        }

        void page(long peer, int offset) {
            token = PurpleRpcRequests.send(owner.slot, "pinned-music", this::current,
                    PurplePinnedMusic.pinnedPage(owner.slot, peer, peer == dialog ? topic : 0, offset),
                    (response, error) -> {
                if (!current()) return;
                if (error != null || !(response instanceof TLRPC.messages_Messages)
                        || response instanceof TLRPC.TL_messages_messagesNotModified) {
                    fail();
                    return;
                }
                ArrayList<TLRPC.Message> messages = ((TLRPC.messages_Messages) response).messages;
                for (TLRPC.Message message : messages) {
                    pins.add(peer, new MessageObject(owner.slot, message, false, false));
                }
                if (!messages.isEmpty()) {
                    int next = messages.get(messages.size() - 1).id;
                    if (next <= 0 || offset != 0 && next >= offset) fail();
                    else page(peer, next);
                } else if (peer == dialog && merged != 0) page(merged, 0);
                else finish();
            }, null, 60000, () -> {
                if (pending == this) pending = null;
            });
        }

        void notice(int text) {
            BulletinFactory.of((FrameLayout) sheet.getContainerView(), sheet.getResourcesProvider())
                    .createSimpleBulletin(R.raw.chats_infotip, LocaleController.getString(text)).show();
        }

        void fail() {
            pending = null;
            notice(R.string.PurpleMusicPinsFailed);
        }

        void finish() {
            pending = null;
            MessageObject current = player.getPlayingMessageObject();
            if (current == null || !current.isMusic() || current.currentAccount != owner.slot
                    || current.getDialogId() != dialog && current.getDialogId() != merged) return;
            ArrayList<MessageObject> songs = pins.oldestFirst(current);
            if (songs.isEmpty()) {
                notice(R.string.PurplePinnedMusicNone);
                return;
            }
            original = new ArrayList<>(player.getPlaylist());
            player.purpleReplaceMusic(songs);
            update.run();
        }
    }
}
