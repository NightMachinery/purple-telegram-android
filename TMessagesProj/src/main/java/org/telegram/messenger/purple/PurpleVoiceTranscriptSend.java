package org.telegram.messenger.purple;

import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SendMessagesHelper.SendMessageParams;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.WeakHashMap;
import java.util.function.Consumer;

public final class PurpleVoiceTranscriptSend {
    private static final WeakHashMap<TLRPC.Message, Consumer<TLRPC.Message>> callbacks = new WeakHashMap<>();

    private PurpleVoiceTranscriptSend() {}

    public static void send(int account, SendMessageParams voice, PurpleVoiceTranscriptPlan plan) {
        if (plan != null) {
            voice.caption = plan.caption;
            if (plan.followups() > 0) {
                final long user = UserConfig.getInstance(account).getClientUserId();
                voice.sendMessageChatArguments = PurpleRecordingSendAs.freeze(
                    account, user, voice.peer, voice.sendMessageChatArguments);
                voice.purpleVoiceTranscriptAck = reply -> reply(account, user, voice, plan, 0, reply);
            }
        }
        SendMessagesHelper.getInstance(account).sendMessage(voice);
    }

    public static void bind(SendMessageParams params, TLRPC.Message local) {
        if (params.purpleVoiceTranscriptAck != null) {
            callbacks.put(local, params.purpleVoiceTranscriptAck);
        }
    }

    public static void finish(Object owner, int serverId) {
        final Consumer<TLRPC.Message> callback = callbacks.remove(owner);
        if (callback == null) {
            return;
        }
        if (serverId == 0) {
            showFailure();
        } else {
            final TLRPC.Message sent = (TLRPC.Message) owner;
            AndroidUtilities.runOnUIThread(() -> callback.accept(sent));
        }
    }

    private static void reply(int account, long user, SendMessageParams voice, PurpleVoiceTranscriptPlan plan,
            int index, TLRPC.Message previous) {
        if (!PurpleRecordingSendAs.sameUser(account, user)) {
            return;
        }
        final MessageObject replyTo = new MessageObject(account, previous, false, false);
        final SendMessageParams next;
        if (plan.attachment != null) {
            next = attachment(voice, replyTo, plan.attachment);
            if (next == null) {
                showFailure();
                return;
            }
        } else {
            next = SendMessageParams.of(plan.replies.get(index), voice.peer, replyTo, voice.replyToTopMsg,
                null, false, null, null, null, voice.notify, voice.scheduleDate, voice.scheduleRepeatPeriod, null, false);
        }
        next.sendMessageChatArguments = voice.sendMessageChatArguments;
        next.monoForumPeer = voice.monoForumPeer;
        next.payStars = voice.payStars;
        next.purpleVoiceTranscriptAck = index + 1 < plan.replies.size()
            ? message -> reply(account, user, voice, plan, index + 1, message)
            : message -> {};
        SendMessagesHelper.getInstance(account).sendMessage(next);
    }

    private static SendMessageParams attachment(SendMessageParams voice, MessageObject reply, String text) {
        File file = null;
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try {
            file = File.createTempFile("voice-transcript-", ".txt", FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE));
            try (FileOutputStream stream = new FileOutputStream(file)) {
                stream.write(bytes);
            }
        } catch (IOException e) {
            if (file != null) {
                file.delete();
            }
            FileLog.e(e);
            return null;
        }

        final TLRPC.TL_document document = new TLRPC.TL_document();
        document.mime_type = "text/plain";
        document.size = bytes.length;
        document.file_reference = new byte[0];
        final TLRPC.TL_documentAttributeFilename name = new TLRPC.TL_documentAttributeFilename();
        name.file_name = "message.txt";
        document.attributes.add(name);
        return SendMessageParams.of(document, null, file.getAbsolutePath(),
            voice.peer, reply, voice.replyToTopMsg, LocaleController.getString(R.string.PurpleVoiceTranscriptAttachment),
            null, null, null, voice.notify, voice.scheduleDate, voice.scheduleRepeatPeriod, 0, null, null, false);
    }

    private static void showFailure() {
        Toast.makeText(ApplicationLoader.applicationContext,
            LocaleController.getString(R.string.PurpleVoiceTranscriptSendFailed), Toast.LENGTH_SHORT).show();
    }
}
