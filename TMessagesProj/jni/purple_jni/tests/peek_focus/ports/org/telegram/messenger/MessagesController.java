package org.telegram.messenger;

import androidx.collection.LongSparseArray;
import org.telegram.tgnet.TLRPC;

public final class MessagesController {
    private static final MessagesController[] INSTANCES = {
        new MessagesController(), new MessagesController(),
        new MessagesController(), new MessagesController()
    };

    public final LongSparseArray<TLRPC.Dialog> dialogs_dict = new LongSparseArray<>();
    private TLRPC.User hostUser;

    public static MessagesController getInstance(int account) {
        return INSTANCES[account];
    }

    public TLRPC.User getUser(Long id) {
        return hostUser != null && hostUser.id == id ? hostUser : null;
    }

    public void setHostUser(TLRPC.User user) {
        hostUser = user;
    }

    public static final class DialogFilter {}
}
