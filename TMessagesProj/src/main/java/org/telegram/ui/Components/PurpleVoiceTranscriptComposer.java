package org.telegram.ui.Components;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.purple.PurpleVoiceTranscriptPlan;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

final class PurpleVoiceTranscriptComposer {
    private Runnable pending;
    private final Runnable expire = () -> pending = null;
    private int recordingVersion;

    void reset() {
        ++recordingVersion;
        AndroidUtilities.cancelRunOnUIThread(expire);
        pending = null;
    }

    void previewReady() {
        final Runnable send = pending;
        AndroidUtilities.cancelRunOnUIThread(expire);
        pending = null;
        if (send != null) {
            send.run();
        }
    }

    boolean waitingForPreview() {
        return pending != null;
    }

    void withPreview(boolean preview, Runnable pause, Runnable send) {
        if (preview) {
            send.run();
        } else if (pending == null) {
            pending = send;
            AndroidUtilities.runOnUIThread(expire, 5000);
            pause.run();
        }
    }

    void chooseOptions(Activity activity, ChatActivity chat, ViewGroup container,
            Theme.ResourcesProvider resources, View anchor, boolean scheduleMode, boolean canSendSilently,
            Utilities.Callback3<Boolean, Integer, Integer> send) {
        final int version = recordingVersion;
        final Utilities.Callback3<Boolean, Integer, Integer> checked = (notify, date, repeat) -> {
            if (recordingVersion == version) {
                send.run(notify, date, repeat);
            }
        };
        final boolean self = UserObject.isUserSelf(chat.getCurrentUser());
        final Runnable schedule = () -> AlertsCreator.createScheduleDatePickerDialog(
            activity, chat.getDialogId(), checked::run, resources);

        if (anchor == null) {
            if (scheduleMode) {
                schedule.run();
            } else {
                checked.run(true, 0, 0);
            }
            return;
        }

        final ItemOptions options = ItemOptions.makeOptions(container, resources, anchor);
        options.add(R.drawable.input_mic, LocaleController.getString(R.string.PurpleSendVoiceAndText), () -> {
            if (scheduleMode) {
                schedule.run();
            } else {
                checked.run(true, 0, 0);
            }
        });
        if (chat.canScheduleMessage() && !scheduleMode) {
            options.add(R.drawable.msg_calendar2,
                LocaleController.getString(self ? R.string.SetReminder : R.string.ScheduleMessage), schedule);
        }
        if (!self && !scheduleMode && canSendSilently) {
            options.add(R.drawable.input_notify_off, LocaleController.getString(R.string.SendWithoutSound),
                () -> checked.run(false, 0, 0));
        }
        options.setupSelectors();
        options.show();
    }

    static final class Request {
        final Object draft;
        final PurpleVoiceTranscriptPlan plan;
        boolean sent;

        Request(Object draft, PurpleVoiceTranscriptPlan plan) {
            this.draft = draft;
            this.plan = plan;
        }

        boolean matches(Object currentDraft) {
            return !sent && draft != null && draft == currentDraft;
        }
    }
}
