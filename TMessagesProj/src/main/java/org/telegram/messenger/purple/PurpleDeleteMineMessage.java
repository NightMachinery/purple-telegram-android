package org.telegram.messenger.purple;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Kind;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Origin;
import org.telegram.tgnet.TLRPC;

import java.util.function.LongFunction;
import java.util.regex.Pattern;

final class PurpleDeleteMineMessage {
    private static final Pattern WEB_URL = Pattern.compile("(?i)(?:^|[^\\p{L}\\d_])(?:https?://|www\\.)[^\\s<>]+");

    static final class Forward {
        final Origin origin;
        final String name;

        Forward(Origin origin, String name) {
            this.origin = origin;
            this.name = name;
        }
    }

    static final class Reply {
        final int topic;
        final boolean reply;

        Reply(int topic, boolean reply) {
            this.topic = topic;
            this.reply = reply;
        }
    }

    static Kind kind(TLRPC.Message message) {
        if (message.rich_message != null) {
            if (MessageObject.isPhoto(message)) {
                return Kind.PHOTO;
            }
            if (MessageObject.isVideoMessage(message)) {
                return Kind.VIDEO;
            }
        }
        if (MessageObject.isMediaEmpty(message)) {
            return Kind.TEXT;
        }
        TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (MessageObject.isPhoto(message)) {
            return Kind.PHOTO;
        }
        if (media instanceof TLRPC.TL_messageMediaPoll) {
            return Kind.POLL;
        }
        if (media instanceof TLRPC.TL_messageMediaContact) {
            return Kind.CONTACT;
        }
        if (MessageObject.isLocationMessage(message)) {
            return Kind.LOCATION;
        }
        if (media == null || media.document == null || media.document instanceof TLRPC.TL_documentEmpty) {
            return null;
        }
        if (MessageObject.isRoundVideoMessage(message)) {
            return Kind.ROUND;
        }
        if (MessageObject.isAnyKindOfStickerOrEmoji(media.document)) {
            return Kind.STICKER;
        }
        if (MessageObject.isVoiceMessage(message)) {
            return Kind.VOICE;
        }
        if (MessageObject.isMusicMessage(message)) {
            return Kind.MUSIC;
        }
        if (MessageObject.isGifMessage(message)) {
            return Kind.GIF;
        }
        return MessageObject.isVideoMessage(message) ? Kind.VIDEO : Kind.FILE;
    }

    static boolean hasLink(TLRPC.Message message) {
        if (MessageObject.getMedia(message) instanceof TLRPC.TL_messageMediaWebPage) {
            return true;
        }
        if (message.entities != null) {
            for (TLRPC.MessageEntity entity : message.entities) {
                if (entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityTextUrl) {
                    return true;
                }
            }
        }
        return message.message != null && WEB_URL.matcher(message.message).find();
    }

    static Forward forward(TLRPC.Message message, LongFunction<TLRPC.Chat> chats, LongFunction<TLRPC.User> users) {
        TLRPC.MessageFwdHeader header = message.fwd_from;
        if (header == null) {
            return new Forward(Origin.WRITTEN, null);
        }
        TLRPC.Peer peer = header.from_id;
        Origin origin = Origin.UNKNOWN;
        String name = header.from_name;
        if (peer instanceof TLRPC.TL_peerUser) {
            origin = Origin.PERSON;
            TLRPC.User user = users.apply(peer.user_id);
            if (user != null) {
                name = UserObject.getUserName(user);
            }
        } else if (peer instanceof TLRPC.TL_peerChat || peer instanceof TLRPC.TL_peerChannel) {
            TLRPC.Chat chat = chats.apply(peer instanceof TLRPC.TL_peerChat ? peer.chat_id : peer.channel_id);
            if (peer instanceof TLRPC.TL_peerChat || ChatObject.isMegagroup(chat)) {
                origin = Origin.GROUP;
            } else if (ChatObject.isChannel(chat)) {
                origin = Origin.CHANNEL;
            }
            if (chat != null) {
                name = chat.title;
            }
        }
        return new Forward(PurpleDeleteMinePlan.classifyOrigin(true, origin,
                peer == null && name != null && !name.isEmpty()), name);
    }

    static Reply reply(TLRPC.Message message) {
        TLRPC.MessageReplyHeader header = message.reply_to;
        if (header == null) {
            return new Reply(1, false);
        }
        if (!(header instanceof TLRPC.TL_messageReplyHeader)) {
            return new Reply(1, true);
        }
        int id = header.reply_to_msg_id;
        int top = header.reply_to_top_id != 0 ? header.reply_to_top_id : id;
        return header.forum_topic ? new Reply(top, id != 0 && id != top) : new Reply(1, id != 0);
    }

    private PurpleDeleteMineMessage() {}
}
