package org.telegram.messenger.purple;

import org.telegram.messenger.MessagesController;

public final class PurpleRoundLimits {
    private static final String KEY = "purple_local_round_minutes";
    private static final int DEFAULT_MINUTES = 5;
    public static final int[] MINUTES = {1, 3, 5, 10};
    private PurpleRoundLimits() { }

    public static int minutes(int account) {
        return normalize(MessagesController.getMainSettings(account).getInt(KEY, DEFAULT_MINUTES));
    }

    public static int normalize(int value) {
        for (int choice : MINUTES) {
            if (value == choice) return value;
        }
        return DEFAULT_MINUTES;
    }

    public static void setMinutes(int account, int minutes) {
        MessagesController.getMainSettings(account).edit().putInt(KEY, normalize(minutes)).apply();
    }

    public static long maximumDurationMs(int account) {
        return minutes(account) * 60_000L;
    }

    public static long composerStopMs(long maximumDurationMs) {
        return maximumDurationMs - 500L;
    }
}
