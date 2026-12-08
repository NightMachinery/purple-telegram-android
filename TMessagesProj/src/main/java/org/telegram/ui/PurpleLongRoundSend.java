package org.telegram.ui;

import android.app.Activity;
import android.os.SystemClock;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.telegram.messenger.*;
import org.telegram.messenger.purple.*;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;

public final class PurpleLongRoundSend {
    private static final int TIMEOUT_MS = 30 * 60_000;
    private static final Map<String, Request> active = new HashMap<>();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "PurpleLongRound"); thread.setDaemon(true); return thread;
    });
    public interface Sender {
        void send(PurpleLongRoundMedia.Output output, SendMessageChatArguments arguments, long paid);
    }
    private PurpleLongRoundSend() { }

    public static boolean fromBin(BaseFragment host, PurpleRecordingEntry item, int account, long dialog,
            long topic, int replyId, boolean original, boolean circles, PurpleRecordingSend.Done done) {
        if (!item.round() || item.durationMs <= PurpleLongRoundPlan.PART_MS) return false;
        final long user = original ? item.userId : UserConfig.getInstance(account).getClientUserId();
        final SendMessageChatArguments arguments = PurpleRecordingSendAs.freeze(account, user, dialog, null);
        if (arguments == null || original && item.account != account) { done.done(false); return true; }
        final WeakReference<Activity> activity = new WeakReference<>(host.getParentActivity());
        worker.execute(() -> {
            MessageObject reply = null, top = null;
            boolean valid = PurpleRecordingSendAs.sameUser(account, user);
            try {
                final MessagesStorage storage = MessagesStorage.getInstance(account);
                final TLRPC.Message replyMessage = replyId == 0 ? null : storage.getMessage(dialog, replyId);
                final TLRPC.Message topMessage = topic == 0 ? null : storage.getMessage(dialog, topic);
                if (topic != 0 && topMessage == null) valid = false;
                if (replyMessage != null) reply = new MessageObject(account, replyMessage, false, false);
                if (topMessage != null) top = new MessageObject(account, topMessage, false, false);
            } catch (Exception failure) { valid = false; }
            final MessageObject frozenReply = reply, frozenTop = top;
            final boolean ready = valid;
            AndroidUtilities.runOnUIThread(() -> {
                if (!ready || !PurpleRecordingSendAs.sameUser(account, user)) { done.done(false); return; }
                start(activity.get(), item, account, user, dialog, arguments, (output, frozen, paid) ->
                        SendMessagesHelper.prepareSendingVideo(AccountInstance.getInstance(account), output.file.getAbsolutePath(),
                                output.info(), null, null, dialog, frozenReply, frozenTop, null, null, null,
                                item.once ? 0x7fffffff : 0, null, true, 0, 0, false, false, null, frozen, 0, paid),
                        () -> done.done(true), -1, -1, circles, 0);
            });
        });
        return true;
    }

    public static void start(BaseFragment host, PurpleRecordingEntry item, int account, long user, long dialog,
            SendMessageChatArguments arguments, Sender sender, Runnable done, long startUs, long endUs, long stars) {
        start(host.getParentActivity(), item, account, user, dialog, arguments, sender, done, startUs, endUs, true, stars);
    }

    private static void start(Activity activity, PurpleRecordingEntry item, int account, long user, long dialog,
            SendMessageChatArguments arguments, Sender sender, Runnable done, long startUs, long endUs,
            boolean circles, long stars) {
        if (arguments == null || !PurpleRecordingSendAs.sameUser(account, user)) return;
        final Request previous = active.get(item.id);
        if (previous != null) {
            if (!previous.replaceablePayment(account, user)) return;
            previous.finish(0);
        }
        final Request request = new Request(activity, item, account, user, dialog, arguments, sender, done);
        active.put(item.id, request);
        AndroidUtilities.runOnUIThread(request.timeout, TIMEOUT_MS);
        request.prepare(circles, startUs, endUs, stars);
    }

    static boolean canCancel(String id) { return active.containsKey(id); }

    static void cancel(String id) {
        final Request request = active.get(id);
        if (request != null) request.cancel();
    }

    private static final class Request {
        final WeakReference<Activity> activity;
        final PurpleRecordingEntry item;
        final int account;
        final long user, dialog;
        final Sender sender;
        final Runnable done;
        final SendMessageChatArguments original;
        final PurpleLongRoundMedia.Work work = new PurpleLongRoundMedia.Work();
        final ArrayDeque<PurpleLongRoundMedia.Output> ready = new ArrayDeque<>();
        final Runnable timeout = () -> finish(R.string.PurpleLongRoundPrepareFailed);
        final long startedAt = SystemClock.elapsedRealtime();
        PurpleLongRoundQueue queue;
        Bulletin progress;
        Bulletin.ProgressLayout progressLayout;
        boolean closed, approved, awaitingPayment;
        long paid;

        Request(Activity activity, PurpleRecordingEntry item, int account, long user, long dialog,
                SendMessageChatArguments original, Sender sender, Runnable done) {
            this.activity = new WeakReference<>(activity);
            this.item = item; this.account = account; this.user = user; this.dialog = dialog;
            this.original = original; this.sender = sender; this.done = done;
        }

        void prepare(boolean circles, long startUs, long endUs, long stars) {
            showProgress();
            worker.execute(() -> {
                try {
                    if (!PurpleRecordingSendAs.sameUser(account, user)) throw new IllegalStateException();
                    PurpleLongRoundMedia.prepare(new File(item.media), FileLoader.getDirectory(FileLoader.MEDIA_DIR_DOCUMENT),
                            circles, startUs, endUs, work,
                            count -> AndroidUtilities.runOnUIThread(() -> confirm(count, stars)),
                            output -> AndroidUtilities.runOnUIThread(() -> prepared(output)));
                } catch (Exception failure) {
                    PurpleLongRoundDiagnostics.failure("request", -1, failure);
                    final int message = failure instanceof PurpleLongRoundSelection.Invalid
                            ? R.string.PurpleLongRoundSelectionInvalid : R.string.PurpleLongRoundPrepareFailed;
                    AndroidUtilities.runOnUIThread(() -> finish(message));
                }
            });
        }

        void showProgress() {
            final Activity host = activity.get();
            if (host == null || host.isFinishing()) return;
            final FrameLayout container = host.findViewById(android.R.id.content);
            if (container == null) return;
            final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
            final Theme.ResourcesProvider resources = fragment == null ? null : fragment.getResourceProvider();
            progressLayout = new Bulletin.ProgressLayout(host, resources);
            progressLayout.textView.setText(text(R.string.PurpleLongRoundPreparing));
            progressLayout.setButton(new Bulletin.UndoButton(host, true, resources)
                    .setText(text(R.string.Cancel)).setUndoAction(this::cancel));
            progress = Bulletin.make(container, progressLayout, TIMEOUT_MS).show();
        }

        void confirm(int count, long stars) {
            if (closed) return;
            if (!PurpleRecordingSendAs.sameUser(account, user)) {
                finish(R.string.PurpleLongRoundPrepareFailed);
                return;
            }
            queue = new PurpleLongRoundQueue(count);
            awaitingPayment = true;
            AlertsCreator.ensurePaidMessageConfirmation(account, dialog, count, value -> {
                if (closed || !awaitingPayment) return;
                awaitingPayment = false;
                if (!PurpleRecordingSendAs.sameUser(account, user)) {
                    finish(R.string.PurpleLongRoundPrepareFailed);
                    return;
                }
                approved = queue.confirm();
                paid = value;
                enqueue();
            }, stars);
        }

        boolean replaceablePayment(int account, long user) {
            return !closed && awaitingPayment && this.account == account && this.user == user;
        }

        void prepared(PurpleLongRoundMedia.Output output) {
            if (closed) return;
            ready.addLast(output);
            enqueue();
        }

        void enqueue() {
            if (closed || !approved || ready.isEmpty()) return;
            if (!PurpleRecordingSendAs.sameUser(account, user)) {
                finish(R.string.PurpleLongRoundPrepareFailed);
                return;
            }
            final int index = queue.begin();
            if (index < 0) return;
            final PurpleLongRoundMedia.Output output = ready.removeFirst();
            final SendMessageChatArguments arguments = PurpleRecordingSendAs.copyFrozen(account, user, dialog, original);
            if (progressLayout != null) {
                progressLayout.textView.setText(LocaleController.formatString(R.string.PurpleLongRoundProgress, index + 1, queue.count));
                progressLayout.setProgress((float) index / queue.count);
            }
            final Runnable failed = () -> finish(R.string.PurpleLongRoundPrepareFailed);
            PurpleRecordingDelivery.sendRetained(item.id, account, user, dialog, arguments, () -> {
                if (closed || !queue.waiting(index)) return;
                if (!PurpleRecordingSendAs.sameUser(account, user)) {
                    failed.run();
                    return;
                }
                try {
                    sender.send(output, arguments, paid);
                    work.handed(output.file);
                    PurpleLongRoundDiagnostics.timing("part_send", index, startedAt);
                } catch (Exception failure) {
                    failed.run();
                }
            }, () -> {
                if (closed || !queue.acknowledge(index)) return;
                PurpleLongRoundDiagnostics.timing("part_queued", index, startedAt);
                if (queue.queued == queue.count) {
                    finish(0);
                    done.run();
                } else {
                    enqueue();
                }
            }, failed);
            AndroidUtilities.runOnUIThread(() -> { if (!closed && queue.waiting(index)) failed.run(); }, 60_000);
        }

        void cancel() {
            finish(queue != null && queue.attempted != 0 ? R.string.PurpleLongRoundPrepareFailed : 0);
        }

        void finish(int message) {
            if (closed) return;
            closed = true;
            work.cancelled.set(true);
            if (queue != null) queue.stop();
            PurpleRecordingDelivery.revoke(item.id);
            active.remove(item.id, this);
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (progress != null) progress.hide();
            worker.execute(work::discard);
            if (message != 0) {
                final CharSequence notice = queue == null || queue.attempted == 0 ? text(message)
                        : LocaleController.formatString(R.string.PurpleLongRoundFailed, queue.queued);
                final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                if (fragment != null) BulletinFactory.of(fragment).createErrorBulletin(notice).show();
                else Toast.makeText(ApplicationLoader.applicationContext, notice, Toast.LENGTH_LONG).show();
            }
        }
    }

    private static String text(int resource) { return LocaleController.getString(resource); }
}
