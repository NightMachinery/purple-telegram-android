package org.telegram.messenger.purple;

/** The active part of one time-pulse session, in elapsed realtime. */
public final class PurpleTimePulseClock {
    private long sampledAt = -1;
    private long activeUntil = -1;
    private long inactiveSince = -1;
    private long activeMillis;

    /**
     * Advances through the previous permitted span and captures the current
     * foreground, lock and input state. Returns the newest completed interval
     * only if it was reached during continuous permitted use.
     */
    public long sample(long now, boolean permitted, long lastInput, long interval, long idle, long reset) {
        if (sampledAt > now) return 0;
        if (sampledAt < 0) {
            sampledAt = now;
        }
        long previousInterval = activeMillis / interval;
        long end = Math.max(sampledAt, Math.min(now, activeUntil));
        activeMillis += end - sampledAt;

        boolean active = permitted && lastInput >= 0 && now - lastInput < idle;
        boolean continuous = active && activeUntil >= now;
        if (inactiveSince < 0 && (!active || !continuous)) {
            inactiveSince = end;
        }
        if (inactiveSince >= 0 && now - inactiveSince >= reset) {
            activeMillis = 0;
            continuous = false;
        }
        if (active) {
            inactiveSince = -1;
        }
        activeUntil = active ? lastInput + idle : -1;
        sampledAt = now;

        long completed = activeMillis / interval;
        return continuous && completed > previousInterval ? completed : 0;
    }

    public static boolean permits(boolean foreground, boolean screenOn, boolean focused,
                                  boolean locked, boolean covered) {
        return foreground && screenOn && focused && !locked && !covered;
    }

    public static int cycleIndex(long completedInterval, int cycleLength) {
        return (int) ((completedInterval - 1) % cycleLength);
    }

    long activeMillis() {
        return activeMillis;
    }
}
