package org.telegram.messenger.purple;

import android.util.LongSparseArray;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.purple.PurpleDeleteMineMessage.Forward;
import org.telegram.messenger.purple.PurpleDeleteMineMessage.Reply;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Kind;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Origin;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Rules;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Traits;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** One active deletion per signed-in account. All job transitions run on the UI thread. */
public final class PurpleDeleteMine {
    private static final PurpleDeleteMine[] accounts = new PurpleDeleteMine[UserConfig.MAX_ACCOUNT_COUNT];

    public enum Status { RUNNING, STOPPING, STOPPED, DELETED, FAILED }

    public static PurpleDeleteMine forAccount(int account) {
        if (accounts[account] == null) {
            accounts[account] = new PurpleDeleteMine(account);
        }
        return accounts[account];
    }

    public static boolean isGroup(TLRPC.Chat chat) {
        return !ChatObject.isNotInChat(chat) && !ChatObject.isMonoForum(chat)
                && (chat instanceof TLRPC.TL_chat || ChatObject.isMegagroup(chat));
    }

    private final int account;
    private final MessagesController messages;
    private final ConnectionsManager connections;
    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private final ArrayList<Runnable> observers = new ArrayList<>();
    private Job visible;

    private PurpleDeleteMine(int account) {
        this.account = account;
        messages = MessagesController.getInstance(account);
        connections = ConnectionsManager.getInstance(account);
        NotificationCenter.getInstance(account).addObserver((id, slot, args) -> {
            queue.clear();
            if (visible != null) {
                visible.abandon();
                visible = null;
                changed();
            }
        }, NotificationCenter.appDidLogout);
    }

    public Job visibleJob() {
        return visible;
    }

    private boolean isBusy() {
        return visible != null && (visible.status == Status.RUNNING || visible.status == Status.STOPPING);
    }

    public boolean willQueue() {
        return isBusy() || !queue.isEmpty();
    }

    public void addObserver(Runnable callback) {
        observers.add(callback);
    }

    public void removeObserver(Runnable callback) {
        observers.remove(callback);
    }

    private void changed() {
        for (Runnable callback : new ArrayList<>(observers)) {
            callback.run();
        }
    }

    public Target target(TLRPC.Chat chat, int topicId) {
        TLRPC.User self = UserConfig.getInstance(account).getCurrentUser();
        return self != null && self.id > 0 && isGroup(chat) && (topicId == 0 || ChatObject.isForum(chat))
                ? new Target(chat, self, topicId) : null;
    }

    public final class Target {
        public final long dialogId;
        public final String title;
        final int topicId;
        private final long self;
        private final TLRPC.InputPeer peer;
        private final TLRPC.InputPeer sender;
        private final TLRPC.InputChannel channel;

        private Target(TLRPC.Chat chat, TLRPC.User self, int topicId) {
            dialogId = -chat.id;
            title = chat.title;
            this.topicId = topicId;
            this.self = self.id;
            peer = messages.getInputPeer(dialogId);
            sender = MessagesController.getInputPeer(self);
            channel = ChatObject.isMegagroup(chat) ? MessagesController.getInputChannel(peer) : null;
        }

        public boolean canRemoveReactions() {
            return topicId == 0 && ChatObject.hasAdminRights(messages.getChat(-dialogId));
        }

        public boolean usesFastPath(PurpleDeleteMinePlan.Range range, Rules rules) {
            return PurpleDeleteMinePlan.useFastPath(channel != null,
                    ChatObject.canUserDoAdminAction(messages.getChat(-dialogId), ChatObject.ACTION_DELETE_MESSAGES),
                    range, rules, topicId);
        }

        boolean isCurrent() {
            TLRPC.Chat chat = messages.getChat(-dialogId);
            return self == UserConfig.getInstance(account).getClientUserId()
                    && isGroup(chat) && (topicId == 0 || ChatObject.isForum(chat));
        }

        SearchCount count(PurpleDeleteMinePlan.Range range, boolean firstOnly, IntConsumer callback) {
            SearchCount count = new SearchCount(new Search(this, range, Rules.ALL_MESSAGES, 0), firstOnly, false,
                    update -> {
                        if (update.finished) {
                            callback.accept(update.count);
                        }
                    });
            count.readPage(0);
            return count;
        }

        SearchCount preview(PurpleDeleteMinePlan.Range range, Rules rules, Consumer<PreviewUpdate> callback) {
            SearchCount count = new SearchCount(new Search(this, range, rules, 0), false, true, callback);
            count.readPage(0);
            return count;
        }
    }

    static final class PreviewItem {
        final int id;
        final int date;
        final int topicId;
        final boolean album;
        final String text;
        final Kind kind;
        final Origin origin;
        final String forwardName;
        final int duration;

        PreviewItem(TLRPC.Message message, int topicId, Kind kind, Forward forward) {
            id = message.id;
            date = message.date;
            this.topicId = topicId;
            album = message.grouped_id != 0;
            text = message.message;
            this.kind = kind;
            origin = forward.origin;
            forwardName = forward.name;
            duration = kind == Kind.VOICE ? voiceDuration(message) : 0;
        }

        private static int voiceDuration(TLRPC.Message message) {
            TLRPC.Document document = MessageObject.getDocument(message);
            if (document != null && document.attributes != null) {
                for (TLRPC.DocumentAttribute attribute : document.attributes) {
                    if (attribute instanceof TLRPC.TL_documentAttributeAudio) {
                        return Math.max(0, (int) attribute.duration);
                    }
                }
            }
            return 0;
        }
    }

    static final class PreviewUpdate {
        final int count;
        final int newestId;
        final boolean finished;
        final List<PreviewItem> items;

        PreviewUpdate(int count, int newestId, boolean finished, ArrayList<PreviewItem> items) {
            this.count = count;
            this.newestId = newestId;
            this.finished = finished;
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
        }
    }

    private static TLRPC.MessagesFilter serverFilter(Kind kind) {
        if (kind == null) {
            return new TLRPC.TL_inputMessagesFilterEmpty();
        }
        switch (kind) {
            case PHOTO: return new TLRPC.TL_inputMessagesFilterPhotos();
            case VIDEO: return new TLRPC.TL_inputMessagesFilterVideo();
            case ROUND: return new TLRPC.TL_inputMessagesFilterRoundVideo();
            case VOICE: return new TLRPC.TL_inputMessagesFilterVoice();
            case MUSIC: return new TLRPC.TL_inputMessagesFilterMusic();
            case FILE: return new TLRPC.TL_inputMessagesFilterDocument();
            case GIF: return new TLRPC.TL_inputMessagesFilterGif();
            case LINK: return new TLRPC.TL_inputMessagesFilterUrl();
            default: return new TLRPC.TL_inputMessagesFilterEmpty();
        }
    }

    private final class Search {
        final Target target;
        final PurpleDeleteMinePlan.Range range;
        final Rules rules;
        final Kind optimized;
        int newestId;
        boolean forceLocal;

        Search(Target target, PurpleDeleteMinePlan.Range range, Rules rules, int newestId) {
            this.target = target;
            this.range = range;
            this.rules = rules;
            this.newestId = newestId;
            optimized = PurpleDeleteMinePlan.serverKind(rules);
        }

        TLRPC.TL_messages_search request(int offset, int limit) {
            TLRPC.TL_messages_search request = new TLRPC.TL_messages_search();
            request.q = "";
            request.peer = target.peer;
            request.from_id = target.sender;
            request.saved_reaction = null;
            request.filter = serverFilter(forceLocal ? null : optimized);
            if (target.topicId != 0) {
                request.flags |= 2;
                request.top_msg_id = target.topicId;
            }
            request.min_date = range.minDate;
            request.max_date = range.maxDate;
            request.offset_id = offset;
            if (newestId != 0 && newestId < Integer.MAX_VALUE) {
                request.max_id = newestId + 1;
            }
            request.limit = limit;
            return request;
        }

        boolean retryLocally(TLRPC.TL_error error) {
            if (forceLocal || optimized == null || error == null || !"INPUT_FILTER_INVALID".equals(error.text)) {
                return false;
            }
            forceLocal = true;
            return true;
        }

        PurpleDeleteMinePlan.Page page(TLObject response, int offset, ArrayList<PreviewItem> previews) {
            if (!(response instanceof TLRPC.messages_Messages)
                    || response instanceof TLRPC.TL_messages_messagesNotModified) {
                return null;
            }
            TLRPC.messages_Messages result = (TLRPC.messages_Messages) response;
            boolean complete = offset == 0 && !result.inexact
                    && (result instanceof TLRPC.TL_messages_messages || result.count == result.messages.size());
            PurpleDeleteMinePlan.Page page = new PurpleDeleteMinePlan.Page(offset, complete);
            LongSparseArray<TLRPC.Chat> chats = new LongSparseArray<>();
            LongSparseArray<TLRPC.User> users = new LongSparseArray<>();
            for (TLRPC.Chat chat : result.chats) {
                chats.put(chat.id, chat);
            }
            for (TLRPC.User user : result.users) {
                users.put(user.id, user);
            }
            for (TLRPC.Message message : result.messages) {
                if (!(message instanceof TLRPC.TL_message) || message.id <= 0
                        || (newestId != 0 && message.id > newestId)
                        || MessageObject.getPeerId(message.peer_id) != target.dialogId
                        || MessageObject.getPeerId(message.from_id) != target.self || !range.includes(message.date)) {
                    page.add(message.id, false);
                    continue;
                }
                Reply reply = PurpleDeleteMineMessage.reply(message);
                if (target.topicId != 0 && reply.topic != target.topicId) {
                    page.add(message.id, false);
                    continue;
                }
                boolean collect = previews != null && previews.size() < PurpleDeleteMinePlan.PREVIEW_LIMIT;
                if (rules.unfiltered() && !collect) {
                    page.add(message.id, true);
                    continue;
                }
                Kind kind = PurpleDeleteMineMessage.kind(message);
                boolean link = PurpleDeleteMineMessage.hasLink(message);
                Forward forward = PurpleDeleteMineMessage.forward(message, id -> {
                    TLRPC.Chat chat = chats.get(id);
                    return chat != null ? chat : messages.getChat(id);
                }, id -> {
                    TLRPC.User user = users.get(id);
                    return user != null ? user : messages.getUser(id);
                });
                Traits traits = new Traits((kind == null ? 0 : kind.bit()) | (link ? Kind.LINK.bit() : 0),
                        forward.origin, kind != Kind.TEXT,
                        message.message != null && !message.message.isEmpty(), reply.reply, message.pinned);
                if (page.add(message.id, PurpleDeleteMinePlan.matches(rules, traits)) && collect) {
                    previews.add(new PreviewItem(message, reply.topic, kind == Kind.TEXT && link ? Kind.LINK : kind, forward));
                }
            }
            return page;
        }
    }

    // The menu probe and the dry run share the same read-only search. The dry
    // run keeps the newest examples while its exact count continues to grow.
    final class SearchCount {
        private final Search search;
        private final boolean firstOnly;
        private final boolean previews;
        private final Consumer<PreviewUpdate> callback;
        private final ArrayList<PreviewItem> items = new ArrayList<>();
        private int count;
        private int requestId;
        private boolean cancelled;

        private SearchCount(Search search, boolean firstOnly, boolean previews, Consumer<PreviewUpdate> callback) {
            this.search = search;
            this.firstOnly = firstOnly;
            this.previews = previews;
            this.callback = callback;
        }

        private void readPage(int offset) {
            if (!search.target.isCurrent()) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (!cancelled) {
                        callback.accept(new PreviewUpdate(-1, 0, true, items));
                    }
                });
                return;
            }
            int limit = firstOnly && offset == 0 ? 1 : PurpleDeleteMinePlan.BATCH_SIZE;
            requestId = send(search.request(offset, limit), (response, error) -> {
                requestId = 0;
                if (cancelled) {
                    return;
                }
                if (search.target.isCurrent() && search.retryLocally(error)) {
                    readPage(offset);
                    return;
                }
                PurpleDeleteMinePlan.Page page = search.target.isCurrent() && error == null
                        ? search.page(response, offset, previews ? items : null) : null;
                if (page == null) {
                    callback.accept(new PreviewUpdate(-1, search.newestId, true, items));
                    return;
                }
                if (previews && search.newestId == 0) {
                    search.newestId = page.newest();
                }
                count += page.size();
                boolean finished = page.nextOffset() == 0 || firstOnly && count > 0;
                callback.accept(new PreviewUpdate(count, search.newestId, finished, items));
                if (!finished && !cancelled) {
                    readPage(page.nextOffset());
                }
            });
        }

        void cancel() {
            cancelled = true;
            if (requestId != 0) {
                connections.cancelRequest(requestId, true);
                requestId = 0;
            }
        }
    }

    void submit(Target target, PurpleDeleteMinePlan.Range range, Rules rules, int newestId, int count, boolean reactions) {
        if (count <= 0 || newestId <= 0 || !target.isCurrent()) {
            return;
        }
        Job job = new Job(target, range, rules, newestId, count, reactions);
        if (willQueue()) {
            queue.add(job);
        } else {
            start(job, false);
        }
    }

    private void start(Job job, boolean queued) {
        visible = job;
        changed();
        if (queued) {
            job.recount(() -> {
                if (job.remaining >= 0) {
                    job.total = job.remaining;
                    job.deleted = 0;
                }
                if (job.remaining > 0) {
                    job.startDeleting();
                } else {
                    job.complete();
                }
            });
        } else {
            job.startDeleting();
        }
    }

    private void expire(Job job) {
        AndroidUtilities.runOnUIThread(() -> {
            if (visible != job) {
                return;
            }
            visible = null;
            if (queue.isEmpty()) {
                changed();
            } else {
                start(queue.remove(), true);
            }
        }, 6000);
    }

    private int send(TLObject request, RequestDelegate callback) {
        return connections.sendRequest(request, (response, error) ->
                AndroidUtilities.runOnUIThread(() -> callback.run(response, error)),
                ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    public final class Job {
        public final Target target;
        private final Search search;
        private final boolean allowFastPath;
        private final boolean reactions;
        private final PurpleDeleteMinePlan.Batches batches = new PurpleDeleteMinePlan.Batches();
        private Status status = Status.RUNNING;
        private int total;
        private int deleted;
        private int remaining = -1;
        private int offset;
        private int requestId;
        private int generation;
        private Runnable retry;
        private boolean writing;
        private boolean searchedToEnd;
        private boolean fastPath;
        private boolean recountingResult;
        private boolean failed;

        private Job(Target target, PurpleDeleteMinePlan.Range range, Rules rules, int newestId, int total, boolean reactions) {
            this.target = target;
            search = new Search(target, range, rules, newestId);
            allowFastPath = target.usesFastPath(range, rules);
            this.total = total;
            this.reactions = reactions && target.canRemoveReactions();
        }

        public Status status() { return status; }
        public int total() { return total; }
        public int deleted() { return deleted; }
        public int remaining() { return remaining; }

        String cancelledText() {
            return remaining < 0
                    ? LocaleController.formatString(R.string.PurpleDeleteMineStopped, deleted, total)
                    : LocaleController.formatString(R.string.PurpleDeleteMineCancelled, deleted, total, remaining);
        }

        public void cancel() {
            if (visible != this || status != Status.RUNNING) {
                return;
            }
            status = Status.STOPPING;
            changed();
            if (!writing) {
                abandon();
                if (recountingResult) {
                    complete();
                } else {
                    recountResult();
                }
            }
        }

        private void abandon() {
            generation++;
            if (retry != null) {
                AndroidUtilities.cancelRunOnUIThread(retry);
                retry = null;
            }
            if (requestId != 0) {
                connections.cancelRequest(requestId, true);
                requestId = 0;
            }
        }

        private void startDeleting() {
            fastPath = allowFastPath && target.usesFastPath(search.range, search.rules);
            if (fastPath) {
                search.newestId = 0;
                deleteHistory();
            } else {
                nextBatch();
            }
        }

        private void request(TLObject rpc, boolean destructive, RequestDelegate reply) {
            if (!target.isCurrent()) {
                failed = true;
                complete();
                return;
            }
            writing = destructive;
            int pending = ++generation;
            requestId = send(rpc, (response, error) -> {
                if (visible != this || pending != generation) {
                    return;
                }
                requestId = 0;
                writing = false;
                if (!target.isCurrent()) {
                    failed = true;
                    complete();
                    return;
                }
                Long delay = error == null ? null : PurpleRpcRetry.floodSeconds(error.text);
                if (delay != null && status == Status.RUNNING) {
                    retry = () -> {
                        retry = null;
                        request(rpc, destructive, reply);
                    };
                    long millis = PurpleRpcRetry.multiply(PurpleRpcRetry.add(delay, 1L), 1000L);
                    AndroidUtilities.runOnUIThread(retry, Math.min(millis, Long.MAX_VALUE / 2));
                } else {
                    reply.run(response, error);
                }
            });
        }

        private void recount(Runnable next) {
            recountPage(0, 0, next);
        }

        private void recountPage(int offset, int count, Runnable next) {
            request(search.request(offset, PurpleDeleteMinePlan.BATCH_SIZE), false, (response, error) -> {
                if (search.retryLocally(error)) {
                    recountPage(offset, count, next);
                    return;
                }
                PurpleDeleteMinePlan.Page page = error == null ? search.page(response, offset, null) : null;
                if (page == null) {
                    remaining = -1;
                } else {
                    int eligible = count + page.size();
                    if (page.nextOffset() != 0) {
                        recountPage(page.nextOffset(), eligible, next);
                        return;
                    }
                    remaining = eligible;
                    if (fastPath) {
                        deleted = Math.max(0, total - remaining);
                    }
                    changed();
                }
                next.run();
            });
        }

        private void deleteHistory() {
            TLRPC.TL_channels_deleteParticipantHistory rpc = new TLRPC.TL_channels_deleteParticipantHistory();
            rpc.channel = target.channel;
            rpc.participant = target.sender;
            request(rpc, true, (response, error) -> {
                if (error != null || !(response instanceof TLRPC.TL_messages_affectedHistory)) {
                    failed = status != Status.STOPPING;
                    recountResult();
                    return;
                }
                TLRPC.TL_messages_affectedHistory affected = (TLRPC.TL_messages_affectedHistory) response;
                refreshChannel(affected.pts);
                if (status == Status.STOPPING) {
                    recountResult();
                } else if (affected.offset > 0) {
                    recount(this::deleteHistory);
                } else {
                    finishMessages();
                }
            });
        }

        private void refreshChannel(int pts) {
            // The fast RPC gives a pts and offset, with no deleted IDs to apply locally.
            TL_update.TL_updateChannelTooLong update = new TL_update.TL_updateChannelTooLong();
            update.channel_id = -target.dialogId;
            update.flags = 1;
            update.pts = pts;
            TLRPC.TL_updateShort updates = new TLRPC.TL_updateShort();
            updates.update = update;
            Utilities.stageQueue.postRunnable(() -> {
                if (target.isCurrent()) {
                    messages.processUpdates(updates, false);
                }
            });
        }

        private void nextBatch() {
            if (status == Status.STOPPING) {
                recountResult();
                return;
            }
            ArrayList<Integer> ids = batches.next();
            if (ids != null) {
                deleteBatch(ids);
            } else if (searchedToEnd) {
                finishMessages();
            } else {
                searchPage();
            }
        }

        private void searchPage() {
            request(search.request(offset, PurpleDeleteMinePlan.BATCH_SIZE), false, (response, error) -> {
                if (search.retryLocally(error)) {
                    searchPage();
                    return;
                }
                PurpleDeleteMinePlan.Page page = error == null ? search.page(response, offset, null) : null;
                if (page == null) {
                    failed = true;
                    recountResult();
                    return;
                }
                offset = page.nextOffset();
                searchedToEnd = offset == 0;
                batches.add(page.ids());
                nextBatch();
            });
        }

        private void deleteBatch(ArrayList<Integer> ids) {
            TLObject request;
            if (target.channel != null) {
                TLRPC.TL_channels_deleteMessages rpc = new TLRPC.TL_channels_deleteMessages();
                rpc.channel = target.channel;
                rpc.id = ids;
                request = rpc;
            } else {
                TLRPC.TL_messages_deleteMessages rpc = new TLRPC.TL_messages_deleteMessages();
                rpc.id = ids;
                rpc.revoke = true;
                request = rpc;
            }
            request(request, true, (response, error) -> {
                if (error == null && response instanceof TLRPC.TL_messages_affectedMessages) {
                    applyDeleted(ids, (TLRPC.TL_messages_affectedMessages) response);
                    deleted += ids.size();
                    changed();
                } else if (error != null && ("MESSAGE_DELETE_FORBIDDEN".equals(error.text)
                        || "MSG_ID_INVALID".equals(error.text) || "MESSAGE_ID_INVALID".equals(error.text))) {
                    batches.bisect(ids);
                } else if (status != Status.STOPPING) {
                    failed = true;
                    recountResult();
                    return;
                }
                nextBatch();
            });
        }

        private void applyDeleted(ArrayList<Integer> ids, TLRPC.TL_messages_affectedMessages affected) {
            TLRPC.TL_updates updates = new TLRPC.TL_updates();
            if (target.channel != null) {
                TL_update.TL_updateDeleteChannelMessages update = new TL_update.TL_updateDeleteChannelMessages();
                update.channel_id = -target.dialogId;
                update.messages = ids;
                update.pts = affected.pts;
                update.pts_count = affected.pts_count;
                updates.updates.add(update);
            } else {
                TL_update.TL_updateDeleteMessages update = new TL_update.TL_updateDeleteMessages();
                update.messages = ids;
                update.pts = affected.pts;
                update.pts_count = affected.pts_count;
                updates.updates.add(update);
            }
            Utilities.stageQueue.postRunnable(() -> {
                if (target.isCurrent()) {
                    messages.processUpdates(updates, false);
                }
            });
        }

        private void finishMessages() {
            if (reactions) {
                if (!target.canRemoveReactions()) {
                    failed = true;
                    recountResult();
                    return;
                }
                TLRPC.TL_messages_deleteParticipantReactions rpc = new TLRPC.TL_messages_deleteParticipantReactions();
                rpc.peer = target.peer;
                rpc.participant = target.sender;
                request(rpc, true, (response, error) -> {
                    if (error == null && response instanceof TLRPC.TL_boolTrue) {
                        MessagesStorage.getInstance(account).deleteAllReactionsFromChat(target.dialogId, target.self, 0);
                    } else if (status != Status.STOPPING) {
                        failed = true;
                    }
                    recountResult();
                });
            } else {
                recountResult();
            }
        }

        private void recountResult() {
            recountingResult = true;
            remaining = -1;
            recount(this::complete);
        }

        private void complete() {
            if (status == Status.STOPPING) {
                status = Status.STOPPED;
                Toast.makeText(ApplicationLoader.applicationContext, cancelledText(), Toast.LENGTH_LONG).show();
            } else {
                status = failed || remaining != 0 ? Status.FAILED : Status.DELETED;
            }
            changed();
            expire(this);
        }
    }
}
