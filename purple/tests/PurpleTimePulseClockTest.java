package org.telegram.messenger.purple;

public final class PurpleTimePulseClockTest {
    private static final long INTERVAL = 5_000L;
    private static final long IDLE = 6_000L;
    private static final long RESET = 12_000L;
    private static int checks;

    private static void equals(long expected, long actual) {
        checks++;
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void state(PurpleTimePulseClock clock, long now, boolean permitted,
                              long input, long pulse, long elapsed) {
        equals(pulse, clock.sample(now, permitted, input, INTERVAL, IDLE, RESET));
        equals(elapsed, clock.activeMillis());
    }

    private static void idleAndBreak() {
        PurpleTimePulseClock clock = new PurpleTimePulseClock();
        state(clock, 0, true, -1, 0, 0);
        state(clock, 1_000, true, 1_000, 0, 0);
        state(clock, 5_999, true, 1_000, 0, 4_999);
        state(clock, 6_000, true, 1_000, 1, 5_000);
        state(clock, 7_000, true, 1_000, 0, 6_000);
        state(clock, 10_000, true, 1_000, 0, 6_000);
        state(clock, 11_000, true, 11_000, 0, 6_000);
        state(clock, 15_000, true, 11_000, 2, 10_000);
        state(clock, 17_000, true, 11_000, 0, 12_000);
        state(clock, 28_999, true, 11_000, 0, 12_000);
        state(clock, 29_000, true, 11_000, 0, 0);
        state(clock, 31_000, true, 31_000, 0, 0);
        state(clock, 36_000, true, 31_000, 1, 5_000);
    }

    private static void gating() {
        equals(1, PurpleTimePulseClock.permits(true, true, true, false, false) ? 1 : 0);
        for (int flag = 0; flag < 5; flag++) {
            boolean allowed = PurpleTimePulseClock.permits(flag != 0, flag != 1, flag != 2, flag == 3, flag == 4);
            equals(0, allowed ? 1 : 0);
            PurpleTimePulseClock clock = new PurpleTimePulseClock();
            state(clock, 0, true, 0, 0, 0);
            state(clock, 4_000, allowed, 0, 0, 4_000);
            state(clock, 5_500, allowed, 0, 0, 4_000);
            state(clock, 5_900, true, 0, 0, 4_000);
            state(clock, 6_500, true, 6_500, 0, 4_100);
            state(clock, 7_400, true, 6_500, 1, 5_000);
            state(clock, 7_500, false, 6_500, 0, 5_100);
            state(clock, 19_500, true, 19_500, 0, 0);
            state(clock, 24_500, true, 19_500, 1, 5_000);
        }
    }

    private static void missedAndDelayed() {
        PurpleTimePulseClock missed = new PurpleTimePulseClock();
        state(missed, 0, true, 0, 0, 0);
        state(missed, 7_000, true, 7_000, 0, 6_000);
        state(missed, 7_001, true, 7_000, 0, 6_001);
        state(missed, 11_000, true, 7_000, 2, 10_000);
        state(missed, 12_000, false, 7_000, 0, 11_000);

        PurpleTimePulseClock blocked = new PurpleTimePulseClock();
        state(blocked, 0, true, 0, 0, 0);
        state(blocked, 5_000, false, 0, 0, 5_000);
        state(blocked, 5_500, true, 5_500, 0, 5_000);
        state(blocked, 6_000, true, 5_500, 0, 5_500);

        PurpleTimePulseClock configured = new PurpleTimePulseClock();
        equals(0, configured.sample(0, true, 0, INTERVAL, 20_000, RESET));
        equals(0, configured.sample(4_000, true, 0, INTERVAL, 20_000, RESET));
        equals(0, configured.sample(4_000, true, 0, 1_000, 20_000, RESET));
        equals(5, configured.sample(5_000, true, 0, 1_000, 20_000, RESET));
    }

    private static void cycle() {
        int[] levels = {0, 1, 0, 1, 0, 2};
        for (int i = 0; i < 30; i++) {
            equals(levels[i % 6], levels[PurpleTimePulseClock.cycleIndex(i + 1, levels.length)]);
        }
        equals(0, PurpleTimePulseClock.cycleIndex(400_000_000L, 1));
    }

    public static void main(String[] args) {
        idleAndBreak();
        gating();
        missedAndDelayed();
        cycle();
        System.out.println("TIME_PULSE_CLOCK_CHECKS=" + checks);
    }
}
