package org.telegram.messenger.purple;

import android.content.Context;
import android.content.Intent;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.view.KeyEvent;

import org.telegram.messenger.MusicPlayerService;

import static org.telegram.messenger.purple.PurpleDiagLog.code;
import static org.telegram.messenger.purple.PurpleDiagLog.count;
import static org.telegram.messenger.purple.PurpleDiagLog.flag;

public final class PurpleMediaKeys {
    public static final String PLAYER = "player";
    public static final String BROWSER = "browser";

    private PurpleMediaKeys() {}

    public static final class Session extends MediaSessionCompat {
        private final String source;
        private int lastState = -1;
        private long lastActions = -1;

        public Session(Context context, String tag, String source) {
            super(context, tag);
            this.source = source;
            PurpleDiagLog.mediaKeys("create", code("source", source));
        }

        @Override
        public void setActive(boolean active) {
            super.setActive(active);
            PurpleDiagLog.mediaKeys("set_active", code("source", source), flag("active", active));
        }

        @Override
        public void setPlaybackState(PlaybackStateCompat playback) {
            super.setPlaybackState(playback);
            int state = playback == null ? PlaybackStateCompat.STATE_NONE : playback.getState();
            long actions = playback == null ? 0 : playback.getActions();
            if (state != lastState || actions != lastActions) {
                lastState = state;
                lastActions = actions;
                PurpleDiagLog.mediaKeys("playback", code("source", source), count("state", state),
                        PurpleDiagLogStore.mediaActions(actions));
            }
        }

        @Override
        public void release() {
            super.release();
            PurpleDiagLog.mediaKeys("release", code("source", source));
        }
    }

    public abstract static class Callback extends MediaSessionCompat.Callback {
        private final String source;

        protected Callback(String source) {
            this.source = source;
        }

        @Override
        public boolean onMediaButtonEvent(Intent intent) {
            key(source, intent);
            return super.onMediaButtonEvent(intent);
        }

        protected final void logTransport(String command) {
            PurpleDiagLog.mediaKeys(command, code("source", source));
        }
    }

    public static void musicReceiver(Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_MEDIA_BUTTON.equals(action)) {
            key("music_receiver", intent);
        } else if (MusicPlayerService.NOTIFY_PLAY.equals(action)) {
            PurpleDiagLog.mediaKeys("play", code("source", "music_receiver"));
        } else if (MusicPlayerService.NOTIFY_PAUSE.equals(action)) {
            PurpleDiagLog.mediaKeys("pause", code("source", "music_receiver"));
        } else if (MusicPlayerService.NOTIFY_NEXT.equals(action)) {
            PurpleDiagLog.mediaKeys("skip_next", code("source", "music_receiver"));
        } else if (MusicPlayerService.NOTIFY_PREVIOUS.equals(action)) {
            PurpleDiagLog.mediaKeys("skip_previous", code("source", "music_receiver"));
        }
    }

    public static void voipReceiver(Intent intent, boolean callActive) {
        key("voip_receiver", intent, flag("call_active", callActive));
    }

    private static void key(String source, Intent intent, PurpleDiagLogStore.Field detail) {
        Object extra = null;
        try {
            if (intent != null && Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
                extra = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            }
        } catch (RuntimeException ignored) {
        }
        if (extra instanceof KeyEvent) {
            KeyEvent key = (KeyEvent) extra;
            PurpleDiagLog.mediaKeys("media_button", code("source", source), count("key_code", key.getKeyCode()),
                    count("key_action", key.getAction()), count("repeat_count", key.getRepeatCount()), detail);
        } else {
            PurpleDiagLog.mediaKeys("media_button", code("source", source), flag("key_present", false), detail);
        }
    }

    private static void key(String source, Intent intent) {
        key(source, intent, null);
    }

    public static void browserConnection(String callerPackage) {
        PurpleDiagLog.mediaKeys("browser_connection", code("source", BROWSER),
                PurpleDiagLogStore.mediaBrowserCaller(callerPackage));
    }

    public static void browserDestroyed() {
        PurpleDiagLog.mediaKeys("browser_destroyed", code("source", BROWSER));
    }

    static void sleepTimer(String event) {
        PurpleDiagLog.mediaKeys(event, code("source", "sleep_timer"));
    }
}
