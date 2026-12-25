package org.telegram.messenger.purple;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.SparseArray;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagePreviewParams;
import org.telegram.messenger.MessageSuggestionParams;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SendMessagesHelper.SendMessageParams;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.secretmedia.EncryptedFileInputStream;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Forwarding out of a chat that restricts it. The server refuses a real
 * forward, and media sent again by reference, so Purple sends new messages
 * with the same content: text with its formatting, and media uploaded from the
 * downloaded file. A copy has no "Forwarded from" header; it starts with the
 * sender's name instead, unless the sender names are hidden.
 */
public final class PurpleForwardCopies {
    private static final int THUMB_SIDE = 320;
    private static final int SECRET_THUMB_SIDE = 90;
    private static final long NOTICE_DELAY = 500;
    private static final long CHECK_DELAY = 30_000;
    private static final int[] EVENTS = {
            NotificationCenter.fileLoaded, NotificationCenter.fileLoadFailed,
            NotificationCenter.messageReceivedByServer, NotificationCenter.messageSendError,
            NotificationCenter.messagesDeleted
    };

    /** Jobs waiting for downloads or uploads. UI thread only. */
    private static final Set<Job> jobs = new HashSet<>();

    private static String lastNotice;
    private static long lastNoticeAt;

    private PurpleForwardCopies() {
    }

    // ---- what the hooks ask -----------------------------------------------

    /** True for a message the server will not forward and Purple sends as a copy. */
    public static boolean restricted(MessageObject message) {
        if (message == null || message.messageOwner == null || message.getId() <= 0 || message.isEphemeral()
                || message.messageOwner instanceof TLRPC.TL_message_secret) {
            return false;
        }
        final long dialogId = message.getDialogId();
        return dialogId != UserObject.VERIFY && !DialogObject.isEncryptedDialog(dialogId)
                && (message.messageOwner.noforwards
                || MessagesController.getInstance(message.currentAccount).isPeerNoForwards(dialogId));
    }

    /**
     * Whether a selected message leaves the Forward button enabled. A
     * restricted one always does: what cannot be copied is skipped with a
     * notice, so it does not block the rest of the selection.
     */
    public static boolean selectable(MessageObject message, boolean noForwards) {
        return restricted(message) || !noForwards && message.canForwardMessage();
    }

    /** Whether one message can be sent as a copy; decides its Forward menu row. */
    public static boolean canCopy(MessageObject message) {
        return restricted(message) && kind(message, false) != PurpleForwardCopyPlan.UNSUPPORTED;
    }

    public static boolean contains(List<MessageObject> messages) {
        if (messages != null) {
            for (MessageObject message : messages) {
                if (restricted(message)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a selection holds anything to send, so that Forward is worth opening. */
    public static boolean anySendable(SparseArray<MessageObject>[] selection) {
        for (SparseArray<MessageObject> messages : selection) {
            for (int i = 0; i < messages.size(); i++) {
                final MessageObject message = messages.valueAt(i);
                if (canCopy(message) || !restricted(message) && message.canForwardMessage()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The preview's second line, which otherwise says the recipient will see a forward. */
    public static CharSequence previewSubtitle(MessagePreviewParams params, CharSequence stock) {
        if (params.forwardMessages == null || !contains(params.forwardMessages.messages)) {
            return stock;
        }
        return LocaleController.getString(params.hideForwardSendersName
                ? R.string.PurpleForwardCopiesPreviewNoNames : R.string.PurpleForwardCopiesPreview);
    }

    /** The note under a restricted message's menu, which otherwise says it cannot be forwarded. */
    public static CharSequence menuNote(MessageObject message, CharSequence stock) {
        return canCopy(message) ? LocaleController.getString(R.string.PurpleForwardCopiesMenuNote) : stock;
    }

    /**
     * Sends the messages if any of them is restricted, in the order given:
     * restricted ones as copies, the others as ordinary forwards. Returns false
     * when the stock forward should run, which includes a price the user has
     * not confirmed yet (stock asks, then calls again).
     */
    public static boolean send(int account, ArrayList<MessageObject> messages, long peer, boolean hideNames,
            boolean hideCaptions, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject topMessage,
            int videoTimestamp, long payStars, long monoForumPeer, MessageSuggestionParams suggestion) {
        if (!contains(messages)) {
            return false;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        if (!DialogObject.isEncryptedDialog(peer)) {
            long price = controller.getSendPaidMessagesStars(peer);
            if (price <= 0) {
                price = DialogObject.getMessagesStarsPrice(controller.isUserContactBlocked(peer));
            }
            if (price != payStars) {
                return false;
            }
        }
        final Job job = new Job(account, peer);
        job.hideNames = hideNames;
        job.hideCaptions = hideCaptions;
        job.notify = notify;
        job.scheduleDate = scheduleDate;
        job.scheduleRepeatPeriod = scheduleRepeatPeriod;
        job.topMessage = topMessage;
        job.videoTimestamp = videoTimestamp;
        job.payStars = payStars;
        job.monoForumPeer = monoForumPeer;
        job.suggestion = suggestion;
        job.start(messages);
        return true;
    }

    // ---- reading a message --------------------------------------------------

    private static int kind(MessageObject message, boolean toSecretChat) {
        final TLRPC.Message owner = message.messageOwner;
        if (owner.action != null && !(owner.action instanceof TLRPC.TL_messageActionEmpty)
                || message.isSponsored() || message.needDrawBluredPreview() || message.isLiveLocation()
                || message.isDice() || owner.ttl != 0 && owner.media != null && owner.media.ttl_seconds != 0) {
            return PurpleForwardCopyPlan.UNSUPPORTED;
        }
        if (owner.rich_message != null) {
            final TL_iv.RichMessage rich = owner.rich_message;
            // Its media goes by reference, which the server refuses here, and
            // sending formatted articles is a Premium feature.
            return !toSecretChat && !rich.part && rich.photos.isEmpty() && rich.documents.isEmpty()
                    && UserConfig.getInstance(message.currentAccount).isPremium()
                    ? PurpleForwardCopyPlan.RICH : PurpleForwardCopyPlan.UNSUPPORTED;
        }
        final TLRPC.MessageMedia media = owner.media;
        if (media == null || media instanceof TLRPC.TL_messageMediaEmpty || media instanceof TLRPC.TL_messageMediaWebPage) {
            return TextUtils.isEmpty(owner.message) ? PurpleForwardCopyPlan.UNSUPPORTED : PurpleForwardCopyPlan.TEXT;
        }
        if (media.ttl_seconds != 0) {
            return PurpleForwardCopyPlan.UNSUPPORTED;
        }
        if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo instanceof TLRPC.TL_photo) {
            return photoSize(message) != null ? PurpleForwardCopyPlan.CAPTION : PurpleForwardCopyPlan.UNSUPPORTED;
        }
        if (media instanceof TLRPC.TL_messageMediaDocument && media.document instanceof TLRPC.TL_document) {
            return message.isSticker() || message.isAnimatedSticker() || message.isRoundVideo()
                    ? PurpleForwardCopyPlan.BARE : PurpleForwardCopyPlan.CAPTION;
        }
        if (media instanceof TLRPC.TL_messageMediaGeo || media instanceof TLRPC.TL_messageMediaVenue
                || media instanceof TLRPC.TL_messageMediaContact && media.phone_number != null) {
            return PurpleForwardCopyPlan.BARE;
        }
        return PurpleForwardCopyPlan.UNSUPPORTED;
    }

    private static TLRPC.PhotoSize photoSize(MessageObject message) {
        final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(message.messageOwner.media.photo.sizes,
                AndroidUtilities.getPhotoSize(true), false, null, true);
        return size == null || size.location == null ? null : size;
    }

    /** The document the copy uploads, or null for a photo or a message without a file. */
    private static TLRPC.Document document(MessageObject message) {
        final TLRPC.MessageMedia media = message.messageOwner.media;
        return media instanceof TLRPC.TL_messageMediaDocument ? media.document : null;
    }

    private static boolean hasFile(MessageObject message) {
        return document(message) != null || message.messageOwner.media instanceof TLRPC.TL_messageMediaPhoto;
    }

    /**
     * Whose words these are, as a stock forward would credit them: the original
     * author of a forwarded message, else its sender. Null for the user's own
     * messages, since the copy comes from them anyway.
     */
    private static String author(int account, MessageObject message) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        if (message.isForwarded()) {
            final boolean own = MessageObject.getPeerId(message.messageOwner.fwd_from.from_id) == self;
            return own ? null : message.getForwardedName();
        }
        final MessagesController controller = MessagesController.getInstance(account);
        final long from = message.getFromChatId();
        if (from == self) {
            return null;
        }
        if (from > 0) {
            final TLRPC.User user = controller.getUser(from);
            return user == null ? null : UserObject.getUserName(user);
        }
        final TLRPC.Chat chat = controller.getChat(-from);
        return chat == null ? null : chat.title;
    }

    /** The message's formatting as the server accepts it from a sender, moved right by {@code shift}. */
    private static ArrayList<TLRPC.MessageEntity> entities(int account, MessageObject message, int shift) {
        final ArrayList<TLRPC.MessageEntity> result = new ArrayList<>();
        for (TLRPC.MessageEntity source : message.messageOwner.entities) {
            TLRPC.MessageEntity entity = null;
            if (source instanceof TLRPC.TL_messageEntityMentionName) {
                final TLRPC.InputUser user = MessagesController.getInstance(account)
                        .getInputUser(((TLRPC.TL_messageEntityMentionName) source).user_id);
                if (user instanceof TLRPC.TL_inputUser || user instanceof TLRPC.TL_inputUserSelf) {
                    final TLRPC.TL_inputMessageEntityMentionName mention = new TLRPC.TL_inputMessageEntityMentionName();
                    mention.user_id = user;
                    mention.length = source.length;
                    entity = mention;
                }
            } else if (!(source instanceof TLRPC.TL_messageEntityUnknown)) {
                final SerializedData out = new SerializedData();
                source.serializeToStream(out);
                final SerializedData in = new SerializedData(out.toByteArray());
                entity = TLRPC.MessageEntity.TLdeserialize(in, in.readInt32(false), false);
                out.cleanup();
                in.cleanup();
            }
            if (entity != null) {
                entity.offset = source.offset + shift;
                result.add(entity);
            }
        }
        return result;
    }

    private static TLRPC.MessageEntity bold(int length) {
        final TLRPC.TL_messageEntityBold entity = new TLRPC.TL_messageEntityBold();
        entity.offset = 0;
        entity.length = length;
        return entity;
    }

    // ---- one forward ----------------------------------------------------------

    /** The file, or the ready sticker, behind one message. */
    private static final class Source {
        final MessageObject message;
        final int kind;
        File file;
        boolean encrypted;
        /** A sticker taken from its set, which can be sent by reference. */
        TLRPC.TL_document sticker;
        Object stickerParent;
        boolean ready;
        boolean failed;

        Source(MessageObject message, int kind) {
            this.message = message;
            this.kind = kind;
        }
    }

    /** Messages sent together: one copy, one album, or a run of ordinary forwards. */
    private static final class Unit {
        final ArrayList<Source> sources = new ArrayList<>();
        ArrayList<MessageObject> stock;

        boolean ready() {
            for (Source source : sources) {
                if (!source.ready && !source.failed) {
                    return false;
                }
            }
            return true;
        }

        boolean hasFiles() {
            for (Source source : sources) {
                if (source.file != null) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class Job implements NotificationCenter.NotificationCenterDelegate {
        final int account;
        final long user;
        final long peer;
        final boolean secret;
        final SendMessageChatArguments arguments;
        boolean hideNames;
        boolean hideCaptions;
        boolean notify;
        int scheduleDate;
        int scheduleRepeatPeriod;
        MessageObject topMessage;
        int videoTimestamp;
        long payStars;
        long monoForumPeer;
        MessageSuggestionParams suggestion;

        private final ArrayList<Unit> units = new ArrayList<>();
        private final HashMap<String, ArrayList<Source>> loading = new HashMap<>();
        private int next;
        private boolean building;
        private boolean pumping;
        private int failures;
        /** Local ids of the copies still on their way; the next unit waits, so uploads cannot overtake. */
        private final HashSet<Integer> sending = new HashSet<>();
        private final Runnable check = this::checkSending;

        Job(int account, long peer) {
            this.account = account;
            this.peer = peer;
            user = UserConfig.getInstance(account).getClientUserId();
            secret = DialogObject.isEncryptedDialog(peer);
            // Whoever the user sends as now stays the sender, however long the downloads take.
            arguments = PurpleRecordingSendAs.freeze(account, user, peer, null);
        }

        void start(ArrayList<MessageObject> messages) {
            final int skipped = split(messages);
            if (units.isEmpty()) {
                notice(LocaleController.formatPluralString("PurpleForwardCopiesNone", skipped));
                return;
            }
            jobs.add(this);
            for (int event : EVENTS) {
                NotificationCenter.getInstance(account).addObserver(this, event);
            }
            for (Unit unit : units) {
                for (Source source : unit.sources) {
                    resolve(source);
                }
            }
            String text = LocaleController.getString(R.string.PurpleForwardCopiesSent);
            int downloads = 0;
            for (ArrayList<Source> waiting : loading.values()) {
                downloads += waiting.size();
            }
            if (downloads > 0) {
                text += " " + LocaleController.formatPluralString("PurpleForwardCopiesDownloading", downloads);
            }
            if (skipped > 0) {
                text += " " + LocaleController.formatPluralString("PurpleForwardCopiesSkipped", skipped);
            }
            notice(text);
            pump();
        }

        /** Fills {@link #units} and returns how many messages cannot be sent. */
        private int split(ArrayList<MessageObject> messages) {
            final TLRPC.Chat chat = peer < 0 && !secret ? MessagesController.getInstance(account).getChat(-peer) : null;
            final TLRPC.UserFull full = peer > 0 ? MessagesController.getInstance(account).getUserFull(peer) : null;
            final long[] groups = new long[messages.size()];
            final int[] kinds = new int[messages.size()];
            for (int i = 0; i < kinds.length; i++) {
                final MessageObject message = messages.get(i);
                if (!restricted(message)) {
                    continue;
                }
                kinds[i] = kind(message, secret);
                groups[i] = secret ? 0 : message.getGroupId();
                if (chat != null && SendMessagesHelper.canSendMessageToChat(chat, message) != 0
                        || full != null && full.voice_messages_forbidden && (message.isVoice() || message.isRoundVideo())) {
                    kinds[i] = PurpleForwardCopyPlan.UNSUPPORTED;
                }
            }
            int skipped = 0;
            final Set<Integer> starts = new HashSet<>(PurpleForwardCopyPlan.starts(groups, kinds));
            Unit unit = null;
            for (int i = 0; i < kinds.length; i++) {
                final MessageObject message = messages.get(i);
                if (!restricted(message)) {
                    if (unit == null || unit.stock == null) {
                        unit = new Unit();
                        unit.stock = new ArrayList<>();
                        units.add(unit);
                    }
                    unit.stock.add(message);
                    continue;
                }
                if (kinds[i] == PurpleForwardCopyPlan.UNSUPPORTED) {
                    skipped++;
                    unit = null;
                    continue;
                }
                if (unit == null || unit.stock != null || starts.contains(i)) {
                    unit = new Unit();
                    units.add(unit);
                }
                unit.sources.add(new Source(message, kinds[i]));
            }
            return skipped;
        }

        // ---- files -----------------------------------------------------------

        private void resolve(Source source) {
            final MessageObject message = source.message;
            if (!hasFile(message)) {
                source.ready = true;
                return;
            }
            final TLRPC.Document document = document(message);
            final TLRPC.InputStickerSet set = document != null && (message.isSticker() || message.isAnimatedSticker())
                    ? MessageObject.getInputStickerSet(document) : null;
            if (set == null || set instanceof TLRPC.TL_inputStickerSetEmpty) {
                find(source);
                return;
            }
            MediaDataController.getInstance(account).getStickerSet(set, null, false, found -> AndroidUtilities.runOnUIThread(() -> {
                if (source.ready || source.failed) {
                    return;
                }
                if (found != null) {
                    for (TLRPC.Document candidate : found.documents) {
                        if (candidate.id == document.id && candidate instanceof TLRPC.TL_document) {
                            source.sticker = (TLRPC.TL_document) candidate;
                            source.stickerParent = found;
                            source.ready = true;
                            break;
                        }
                    }
                }
                if (!source.ready) {
                    find(source);
                }
                pump();
            }));
        }

        private void find(Source source) {
            final MessageObject message = source.message;
            final FileLoader loader = FileLoader.getInstance(account);
            final String attached = message.messageOwner.attachPath;
            final File[] places = {
                    TextUtils.isEmpty(attached) ? null : new File(attached),
                    loader.getPathToMessage(message.messageOwner),
                    loader.getPathToMessage(message.messageOwner, true, true),
            };
            for (File place : places) {
                final PurpleMediaSaveSource found = PurpleMediaSaveSource.find(place, place != places[0], null, null);
                if (found != null && found.file.length() > 0) {
                    source.file = found.file;
                    source.encrypted = found.encrypted;
                    source.ready = true;
                    return;
                }
            }
            final TLRPC.Document document = document(message);
            final TLRPC.PhotoSize size = document == null ? photoSize(message) : null;
            final String name = FileLoader.getAttachFileName(document != null ? document : size);
            ArrayList<Source> waiting = loading.get(name);
            if (waiting == null) {
                waiting = new ArrayList<>();
                loading.put(name, waiting);
            }
            waiting.add(source);
            if (document != null) {
                loader.loadFile(document, message, FileLoader.PRIORITY_NORMAL_UP, 0);
            } else {
                loader.loadFile(ImageLocation.getForObject(size, message.messageOwner.media.photo), message, "jpg",
                        FileLoader.PRIORITY_NORMAL_UP, 0);
            }
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (id == NotificationCenter.messageReceivedByServer || id == NotificationCenter.messageSendError) {
                if (sending.remove((Integer) args[0])) {
                    pump();
                }
                return;
            }
            if (id == NotificationCenter.messagesDeleted) {
                if (sending.removeAll((ArrayList<?>) args[0])) {
                    pump();
                }
                return;
            }
            final ArrayList<Source> waiting = loading.remove((String) args[0]);
            if (waiting == null) {
                return;
            }
            for (Source source : waiting) {
                if (id == NotificationCenter.fileLoaded && args.length > 1 && args[1] instanceof File) {
                    final File file = (File) args[1];
                    source.file = file;
                    source.encrypted = file.getName().endsWith(".enc");
                    source.ready = true;
                } else {
                    source.failed = true;
                }
            }
            pump();
        }

        // ---- sending ---------------------------------------------------------

        /** Sends every unit whose files are here, in order, and stops at the first that waits. */
        private void pump() {
            if (building || pumping || !sending.isEmpty() || !jobs.contains(this)) {
                return;
            }
            pumping = true;
            while (next < units.size()) {
                if (arguments == null || !PurpleRecordingSendAs.sameUser(account, user)) {
                    next = units.size();
                    failures = 0;
                    break;
                }
                final Unit unit = units.get(next);
                if (!unit.ready()) {
                    pumping = false;
                    return;
                }
                next++;
                if (unit.stock != null) {
                    SendMessagesHelper.getInstance(account).sendMessage(unit.stock, peer, hideNames, hideCaptions, notify,
                            scheduleDate, scheduleRepeatPeriod, topMessage, videoTimestamp, payStars, monoForumPeer, suggestion);
                    continue;
                }
                if (!unit.hasFiles()) {
                    sendAll(build(unit));
                    continue;
                }
                building = true;
                pumping = false;
                Utilities.globalQueue.postRunnable(() -> {
                    final ArrayList<Prepared> prepared = prepare(unit);
                    AndroidUtilities.runOnUIThread(() -> {
                        building = false;
                        if (arguments != null && PurpleRecordingSendAs.sameUser(account, user)) {
                            final int before = UserConfig.getInstance(account).getNewMessageId();
                            sendAll(build(prepared, unit.sources.size() - prepared.size()));
                            if (next < units.size()) {
                                await(before, UserConfig.getInstance(account).getNewMessageId());
                            }
                        }
                        pump();
                    });
                });
                return;
            }
            pumping = false;
            jobs.remove(this);
            for (int event : EVENTS) {
                NotificationCenter.getInstance(account).removeObserver(this, event);
            }
            if (failures > 0) {
                notice(LocaleController.formatPluralString("PurpleForwardCopiesFailed", failures));
            }
        }

        /** Waits for the copies whose local ids, which count down, lie between the two. */
        private void await(int before, int after) {
            for (int id = before - 1; id > after; id--) {
                sending.add(id);
            }
            if (scheduleDate == 0 && !sending.isEmpty()) {
                AndroidUtilities.cancelRunOnUIThread(check);
                AndroidUtilities.runOnUIThread(check, CHECK_DELAY);
            }
        }

        /** Goes on when nothing in the chat is being sent, should an event ever be missed. */
        private void checkSending() {
            if (sending.isEmpty() || !jobs.contains(this)) {
                return;
            }
            if (!PurpleRecordingSendAs.sameUser(account, user)
                    || SendMessagesHelper.getInstance(account).getSendingMessageId(peer) == 0) {
                sending.clear();
                pump();
                return;
            }
            AndroidUtilities.runOnUIThread(check, CHECK_DELAY);
        }

        private void sendAll(ArrayList<SendMessageParams> copies) {
            for (SendMessageParams params : copies) {
                SendMessagesHelper.getInstance(account).sendMessage(params);
            }
        }

        /** Copies the unit's files, so that sending cannot move the original's cached file. */
        private ArrayList<Prepared> prepare(Unit unit) {
            final ArrayList<Prepared> result = new ArrayList<>();
            for (Source source : unit.sources) {
                if (source.failed) {
                    continue;
                }
                final Prepared item = new Prepared(source);
                try {
                    if (source.file != null && document(source.message) != null) {
                        item.file = copyFile(source);
                        if (!FileLoader.checkUploadFileSize(account, item.file.length())) {
                            item.file.delete();
                            continue;
                        }
                        item.document = newDocument(source, item.file);
                    } else if (source.file != null) {
                        item.photo = newPhoto(source);
                    }
                    result.add(item);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            return result;
        }

        private ArrayList<SendMessageParams> build(Unit unit) {
            final ArrayList<Prepared> prepared = new ArrayList<>();
            for (Source source : unit.sources) {
                if (!source.failed) {
                    prepared.add(new Prepared(source));
                }
            }
            return build(prepared, unit.sources.size() - prepared.size());
        }

        private ArrayList<SendMessageParams> build(ArrayList<Prepared> items, int lost) {
            failures += lost;
            final ArrayList<SendMessageParams> result = new ArrayList<>();
            if (items.isEmpty()) {
                return result;
            }
            final MessagesController controller = MessagesController.getInstance(account);
            final TLRPC.Chat chat = peer < 0 && !secret ? controller.getChat(-peer) : null;
            final boolean extras = payStars == 0
                    && !(chat != null && chat.slowmode_enabled && !ChatObject.hasAdminRights(chat));
            final ArrayList<PurpleForwardCopyPlan.Item> plan = new ArrayList<>();
            for (Prepared item : items) {
                final int kind = item.source.kind;
                final String text = item.source.message.messageOwner.message;
                final boolean silent = kind == PurpleForwardCopyPlan.BARE || kind == PurpleForwardCopyPlan.RICH
                        || kind == PurpleForwardCopyPlan.CAPTION && hideCaptions;
                plan.add(new PurpleForwardCopyPlan.Item(kind, silent || text == null ? 0 : text.length()));
            }
            final String name = hideNames ? null : author(account, items.get(0).source.message);
            final PurpleForwardCopyPlan.Unit placed = PurpleForwardCopyPlan.place(plan, name,
                    controller.maxMessageLength, controller.getCaptionMaxLengthLimit(), extras);
            int remaining = 0;
            for (int i = 0; i < items.size(); i++) {
                if (placed.dropped[i]) {
                    failures++;
                } else {
                    remaining++;
                }
            }
            if (placed.nameBefore) {
                final ArrayList<TLRPC.MessageEntity> style = new ArrayList<>();
                style.add(bold(name.length()));
                result.add(finish(text(name + ":", null, style)));
            }
            final long group = remaining > 1 ? Utilities.random.nextLong() : 0;
            for (int i = 0; i < items.size(); i++) {
                if (placed.dropped[i]) {
                    continue;
                }
                remaining--;
                final HashMap<String, String> extra = new HashMap<>();
                if (group != 0) {
                    extra.put("groupId", "" + group);
                    if (remaining == 0) {
                        extra.put("final", "1");
                    }
                }
                final boolean withText = plan.get(i).textLength > 0 && !placed.textAfter[i];
                result.add(finish(items.get(i).params(placed.nameAt == i ? name : null, withText, extra)));
            }
            for (int i = 0; i < items.size(); i++) {
                if (placed.textAfter[i] && !placed.dropped[i]) {
                    final MessageObject message = items.get(i).source.message;
                    result.add(finish(text(message.messageOwner.message, null, entities(account, message, 0))));
                }
            }
            return result;
        }

        private SendMessageParams text(String text, TLRPC.WebPage page, ArrayList<TLRPC.MessageEntity> style) {
            return SendMessageParams.of(text, peer, null, topMessage, page, page != null, style, null, null, notify,
                    scheduleDate, scheduleRepeatPeriod, null, false);
        }

        private SendMessageParams finish(SendMessageParams params) {
            params.sendMessageChatArguments = arguments;
            params.payStars = payStars;
            params.monoForumPeer = monoForumPeer;
            params.suggestionParams = suggestion;
            return params;
        }

        private File copyFile(Source source) throws Exception {
            // The downloaded file's own extension: a voice or round video has no file name to take it from.
            final String name = source.encrypted
                    ? source.file.getName().substring(0, source.file.getName().length() - ".enc".length())
                    : source.file.getName();
            final int dot = name.lastIndexOf('.');
            final File target = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE),
                    "copy_" + System.currentTimeMillis() + "_" + SharedConfig.getLastLocalId()
                            + (dot < 0 ? "" : name.substring(dot)));
            SharedConfig.saveConfig();
            boolean complete = false;
            try (FileInputStream in = source.encrypted
                    ? new EncryptedFileInputStream(source.file, new File(FileLoader.getInternalCacheDir(), source.file.getName() + ".key"))
                    : new FileInputStream(source.file); OutputStream out = new FileOutputStream(target)) {
                PurpleMediaSaveStream.copy(in, out, in.getChannel().size(), source.encrypted);
                complete = true;
            } finally {
                if (!complete) {
                    target.delete();
                }
            }
            return target;
        }

        private TLRPC.TL_photo newPhoto(Source source) throws Exception {
            final File plain = source.encrypted ? copyFile(source) : source.file;
            try {
                final TLRPC.PhotoSize size = photoSize(source.message);
                final boolean large = size != null && Math.max(size.w, size.h) > AndroidUtilities.getPhotoSize(false);
                final TLRPC.TL_photo photo = SendMessagesHelper.getInstance(account)
                        .generatePhotoSizes(null, plain.getAbsolutePath(), null, large);
                if (photo == null) {
                    throw new IOException("unreadable photo");
                }
                return photo;
            } finally {
                if (source.encrypted) {
                    plain.delete();
                }
            }
        }

        private TLRPC.TL_document newDocument(Source source, File file) {
            final TLRPC.Document original = document(source.message);
            final TLRPC.TL_document document = new TLRPC.TL_document();
            document.file_reference = new byte[0];
            document.dc_id = Integer.MIN_VALUE;
            document.id = SharedConfig.getLastLocalId();
            document.user_id = user;
            document.date = ConnectionsManager.getInstance(account).getCurrentTime();
            document.mime_type = original.mime_type;
            document.size = file.length();
            SharedConfig.saveConfig();
            boolean video = false;
            for (TLRPC.DocumentAttribute attribute : original.attributes) {
                video |= attribute instanceof TLRPC.TL_documentAttributeVideo;
                final TLRPC.DocumentAttribute copy = attribute(attribute, secret);
                if (copy != null) {
                    document.attributes.add(copy);
                }
            }
            final Bitmap picture = thumbnail(source, file, video);
            if (picture != null) {
                final int side = secret ? SECRET_THUMB_SIDE : THUMB_SIDE;
                final TLRPC.PhotoSize thumb = ImageLoader.scaleAndSaveImage(picture, side, side, secret ? 55 : 80, secret);
                if (thumb != null) {
                    document.thumbs.add(thumb);
                    document.flags |= 1;
                }
                picture.recycle();
            }
            return document;
        }

        /** The original's own thumbnail when it is on disk, else a frame of the video. */
        private Bitmap thumbnail(Source source, File file, boolean video) {
            if (source.message.isSticker() || source.message.isAnimatedSticker()) {
                return null;
            }
            try {
                final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(document(source.message).thumbs,
                        THUMB_SIDE, false, null, true);
                if (size != null && size.location != null) {
                    final File cached = FileLoader.getInstance(account).getPathToAttach(size, true);
                    final Bitmap picture = cached.isFile() ? BitmapFactory.decodeFile(cached.getAbsolutePath()) : null;
                    if (picture != null) {
                        return picture;
                    }
                }
                return video ? SendMessagesHelper.createVideoThumbnail(file.getAbsolutePath(),
                        MediaStore.Video.Thumbnails.MINI_KIND) : null;
            } catch (Throwable e) {
                FileLog.e(e);
                return null;
            }
        }

        /** One message with everything it needs to be sent. */
        private final class Prepared {
            final Source source;
            File file;
            TLRPC.TL_document document;
            TLRPC.TL_photo photo;

            Prepared(Source source) {
                this.source = source;
            }

            SendMessageParams params(String name, boolean withText, HashMap<String, String> extra) {
                final MessageObject message = source.message;
                final TLRPC.Message owner = message.messageOwner;
                final TLRPC.MessageMedia media = owner.media;
                if (source.kind == PurpleForwardCopyPlan.RICH) {
                    return SendMessageParams.ofRichMessage(rich(owner.rich_message, name), peer, null, topMessage, null,
                            extra, notify, scheduleDate, scheduleRepeatPeriod);
                }
                final String prefix = name == null ? "" : withText ? name + PurpleForwardCopyPlan.NAME_END : name + ":";
                final String text = prefix + (withText ? owner.message : "");
                final ArrayList<TLRPC.MessageEntity> style = withText
                        ? entities(account, message, prefix.length()) : new ArrayList<>();
                if (name != null) {
                    style.add(0, bold(name.length()));
                }
                final SendMessageParams params;
                if (source.kind == PurpleForwardCopyPlan.TEXT) {
                    params = text(text, media == null ? null : media.webpage, style);
                } else if (source.sticker != null) {
                    params = SendMessageParams.of(source.sticker, null, null, peer, null, topMessage, null, null, null,
                            null, notify, scheduleDate, scheduleRepeatPeriod, 0, source.stickerParent, null, false);
                } else if (document != null) {
                    if (plainFile(document)) {
                        extra.put("forceDocument", "1");
                    }
                    params = SendMessageParams.of(document, null, file.getAbsolutePath(), peer, null, topMessage, text,
                            style, null, extra, notify, scheduleDate, scheduleRepeatPeriod, 0, null, null, false, media.spoiler);
                } else if (photo != null) {
                    params = SendMessageParams.of(photo, null, peer, null, topMessage, text, style, null, extra, notify,
                            scheduleDate, scheduleRepeatPeriod, 0, null, false, media.spoiler);
                } else if (media instanceof TLRPC.TL_messageMediaContact) {
                    params = SendMessageParams.of(contact(media), peer, null, topMessage, null, null, notify,
                            scheduleDate, scheduleRepeatPeriod);
                } else {
                    params = SendMessageParams.of(media, peer, null, topMessage, null, null, notify, scheduleDate,
                            scheduleRepeatPeriod);
                }
                params.invert_media = owner.invert_media;
                return params;
            }
        }
    }

    // ---- building blocks -------------------------------------------------------

    /**
     * An attribute as today's schema writes it. A message read back from the
     * database can hold an older form, which the server refuses in a request.
     */
    private static TLRPC.DocumentAttribute attribute(TLRPC.DocumentAttribute source, boolean secret) {
        if (source instanceof TLRPC.TL_documentAttributeVideo) {
            final TLRPC.TL_documentAttributeVideo video = secret
                    ? new TLRPC.TL_documentAttributeVideo_layer159() : new TLRPC.TL_documentAttributeVideo();
            video.duration = source.duration;
            video.w = source.w;
            video.h = source.h;
            video.round_message = source.round_message;
            video.supports_streaming = !secret && source.supports_streaming;
            video.nosound = !secret && source.nosound;
            return video;
        }
        if (source instanceof TLRPC.TL_documentAttributeAudio) {
            final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
            audio.voice = source.voice;
            audio.duration = source.duration;
            audio.title = source.title;
            audio.performer = source.performer;
            audio.waveform = source.waveform;
            audio.flags = (source.title != null ? 1 : 0) | (source.performer != null ? 2 : 0)
                    | (source.waveform != null ? 4 : 0);
            return audio;
        }
        if (source instanceof TLRPC.TL_documentAttributeSticker) {
            final TLRPC.TL_documentAttributeSticker sticker = new TLRPC.TL_documentAttributeSticker();
            sticker.alt = source.alt == null ? "" : source.alt;
            sticker.stickerset = new TLRPC.TL_inputStickerSetEmpty();
            return sticker;
        }
        if (source instanceof TLRPC.TL_documentAttributeFilename) {
            final TLRPC.TL_documentAttributeFilename name = new TLRPC.TL_documentAttributeFilename();
            name.file_name = source.file_name;
            return name;
        }
        if (source instanceof TLRPC.TL_documentAttributeImageSize) {
            final TLRPC.TL_documentAttributeImageSize size = new TLRPC.TL_documentAttributeImageSize();
            size.w = source.w;
            size.h = source.h;
            return size;
        }
        return source instanceof TLRPC.TL_documentAttributeAnimated ? new TLRPC.TL_documentAttributeAnimated() : null;
    }

    /** A file sent as a file, which the server must not turn into a photo or a video. */
    private static boolean plainFile(TLRPC.Document document) {
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (!(attribute instanceof TLRPC.TL_documentAttributeFilename)
                    && !(attribute instanceof TLRPC.TL_documentAttributeImageSize)) {
                return false;
            }
        }
        return true;
    }

    private static TLRPC.User contact(TLRPC.MessageMedia media) {
        final TLRPC.User contact = new TLRPC.TL_userRequest_old2();
        contact.phone = media.phone_number;
        contact.first_name = media.first_name;
        contact.last_name = media.last_name;
        contact.id = media.user_id;
        final TLRPC.RestrictionReason card = new TLRPC.RestrictionReason();
        card.platform = "";
        card.reason = "";
        card.text = media.vcard == null ? "" : media.vcard;
        contact.restriction_reason.add(card);
        return contact;
    }

    private static TL_iv.RichMessage rich(TL_iv.RichMessage source, String name) {
        final TL_iv.RichMessage copy = new TL_iv.RichMessage();
        copy.rtl = source.rtl;
        if (name != null) {
            final TL_iv.textPlain plain = new TL_iv.textPlain();
            plain.text = name + ":";
            final TL_iv.textBold bold = new TL_iv.textBold();
            bold.text = plain;
            final TL_iv.pageBlockParagraph paragraph = new TL_iv.pageBlockParagraph();
            paragraph.text = bold;
            copy.blocks.add(paragraph);
        }
        copy.blocks.addAll(source.blocks);
        return copy;
    }

    /** Shows a notice once the chat picker is gone; one forward to several chats says it once. */
    private static void notice(String text) {
        final long now = System.currentTimeMillis();
        if (text.equals(lastNotice) && now - lastNoticeAt < 2 * NOTICE_DELAY) {
            return;
        }
        lastNotice = text;
        lastNoticeAt = now;
        AndroidUtilities.runOnUIThread(() -> {
            final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
            if (fragment != null && BulletinFactory.canShowBulletin(fragment)) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.forward, text).show();
            } else {
                Toast.makeText(ApplicationLoader.applicationContext, text, Toast.LENGTH_LONG).show();
            }
        }, NOTICE_DELAY);
    }
}
