package org.telegram.messenger.purple;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;

import java.util.ArrayDeque;
import java.util.ArrayList;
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

    public Target target(TLRPC.Chat chat) {
        TLRPC.User self = UserConfig.getInstance(account).getCurrentUser();
        return self != null && self.id > 0 && isGroup(chat) ? new Target(chat, self) : null;
    }

    public final class Target {
        public final long dialogId;
        public final String title;
        private final long self;
        private final TLRPC.InputPeer peer;
        private final TLRPC.InputPeer sender;
        private final TLRPC.InputChannel channel;

        private Target(TLRPC.Chat chat, TLRPC.User self) {
            dialogId = -chat.id;
            title = chat.title;
            this.self = self.id;
            peer = messages.getInputPeer(dialogId);
            sender = MessagesController.getInputPeer(self);
            channel = ChatObject.isMegagroup(chat) ? MessagesController.getInputChannel(peer) : null;
        }

        public boolean canRemoveReactions() {
            return ChatObject.hasAdminRights(messages.getChat(-dialogId));
        }

        public boolean usesFastPath(PurpleDeleteMinePlan.Range range) {
            return PurpleDeleteMinePlan.useFastPath(channel != null,
                    ChatObject.canUserDoAdminAction(messages.getChat(-dialogId), ChatObject.ACTION_DELETE_MESSAGES),
                    range);
        }

        boolean isCurrent() {
            return self == UserConfig.getInstance(account).getClientUserId()
                    && isGroup(messages.getChat(-dialogId));
        }

        SearchCount count(PurpleDeleteMinePlan.Range range, boolean firstOnly, IntConsumer callback) {
            SearchCount count = new SearchCount(this, range, firstOnly, callback);
            count.readPage(0);
            return count;
        }

        private TLRPC.TL_messages_search search(PurpleDeleteMinePlan.Range range, int offset, int limit) {
            TLRPC.TL_messages_search request = new TLRPC.TL_messages_search();
            request.q = "";
            request.peer = peer;
            request.from_id = sender;
            request.saved_reaction = null;
            request.filter = new TLRPC.TL_inputMessagesFilterEmpty();
            request.min_date = range.minDate;
            request.max_date = range.maxDate;
            request.offset_id = offset;
            request.limit = limit;
            return request;
        }

        private boolean matches(TLRPC.Message message, PurpleDeleteMinePlan.Range range) {
            return message instanceof TLRPC.TL_message && message.id > 0
                    && MessageObject.getPeerId(message.peer_id) == dialogId
                    && MessageObject.getPeerId(message.from_id) == self && range.includes(message.date);
        }

        private PurpleDeleteMinePlan.Page page(TLObject response, PurpleDeleteMinePlan.Range range, int offset) {
            if (!(response instanceof TLRPC.messages_Messages)
                    || response instanceof TLRPC.TL_messages_messagesNotModified) {
                return null;
            }
            TLRPC.messages_Messages result = (TLRPC.messages_Messages) response;
            boolean complete = offset == 0 && !result.inexact
                    && (result instanceof TLRPC.TL_messages_messages || result.count == result.messages.size());
            PurpleDeleteMinePlan.Page page = new PurpleDeleteMinePlan.Page(offset, complete);
            for (TLRPC.Message message : result.messages) {
                page.add(message.id, matches(message, range));
            }
            return page;
        }
    }

    // Telegram's search total can include service messages. Inspect the same
    // records the batch deletion will target, and stop early for menu visibility.
    final class SearchCount {
        private final Target target;
        private final PurpleDeleteMinePlan.Range range;
        private final boolean firstOnly;
        private final IntConsumer callback;
        private int count;
        private int requestId;
        private boolean cancelled;

        private SearchCount(Target target, PurpleDeleteMinePlan.Range range, boolean firstOnly, IntConsumer callback) {
            this.target = target;
            this.range = range;
            this.firstOnly = firstOnly;
            this.callback = callback;
        }

        private void readPage(int offset) {
            if (!target.isCurrent()) {
                callback.accept(-1);
                return;
            }
            int limit = firstOnly && offset == 0 ? 1 : PurpleDeleteMinePlan.BATCH_SIZE;
            requestId = send(target.search(range, offset, limit), (response, error) -> {
                requestId = 0;
                if (cancelled) {
                    return;
                }
                PurpleDeleteMinePlan.Page page = target.isCurrent() && error == null ? target.page(response, range, offset) : null;
                if (page == null) {
                    callback.accept(-1);
                    return;
                }
                count += page.size();
                if (page.nextOffset() == 0 || firstOnly && count > 0) {
                    callback.accept(count);
                } else {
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

    public void submit(Target target, PurpleDeleteMinePlan.Range range, int count, boolean reactions) {
        if (count <= 0 || !target.isCurrent()) {
            return;
        }
        Job job = new Job(target, range, count, reactions);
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
        private final PurpleDeleteMinePlan.Range range;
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
        private boolean recountingResult;
        private boolean failed;

        private Job(Target target, PurpleDeleteMinePlan.Range range, int total, boolean reactions) {
            this.target = target;
            this.range = range;
            this.total = total;
            this.reactions = reactions;
        }

        public Status status() { return status; }
        public int total() { return total; }
        public int deleted() { return deleted; }
        public int remaining() { return remaining; }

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
            if (target.usesFastPath(range)) {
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
            request(target.search(range, offset, PurpleDeleteMinePlan.BATCH_SIZE), false, (response, error) -> {
                PurpleDeleteMinePlan.Page page = error == null ? target.page(response, range, offset) : null;
                if (page == null) {
                    remaining = -1;
                } else {
                    int eligible = count + page.size();
                    if (page.nextOffset() != 0) {
                        recountPage(page.nextOffset(), eligible, next);
                        return;
                    }
                    remaining = eligible;
                    deleted = Math.max(0, total - remaining);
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
            request(target.search(range, offset, PurpleDeleteMinePlan.BATCH_SIZE), false, (response, error) -> {
                PurpleDeleteMinePlan.Page page = error == null ? target.page(response, range, offset) : null;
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
            } else {
                status = failed || remaining != 0 ? Status.FAILED : Status.DELETED;
            }
            changed();
            expire(this);
        }
    }
}
