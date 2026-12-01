package org.telegram.messenger.purple;

import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PurpleTimePulseSettings {
    public enum Level { GENTLE, STRONGER, VERY_STRONG }

    private static final Level[] LEVELS = Level.values();

    public static final class Look {
        public final int color;
        public final double strength;
        public final int breaths;

        private Look(int color, double strength, int breaths) {
            this.color = color;
            this.strength = strength;
            this.breaths = breaths;
        }
    }

    private static final PurpleTimePulseSettings DEFAULT = new PurpleTimePulseSettings(
            true, true, 300, 120, 300,
            new Level[]{Level.GENTLE, Level.STRONGER, Level.GENTLE, Level.STRONGER, Level.GENTLE, Level.VERY_STRONG},
            new Look[]{new Look(0xff38b6a5, .32, 1), new Look(0xfff5ac49, .50, 2),
                    new Look(0xffee67b3, .72, 3)});

    private static volatile PurpleTimePulseSettings current = DEFAULT;

    public final boolean enabled;
    public final boolean label;
    public final int intervalSeconds;
    public final int idleAfterSeconds;
    public final int resetAfterSeconds;
    private final Level[] cycle;
    private final Look[] looks;

    private PurpleTimePulseSettings(boolean enabled, boolean label, int intervalSeconds,
                                    int idleAfterSeconds, int resetAfterSeconds,
                                    Level[] cycle, Look[] looks) {
        this.enabled = enabled;
        this.label = label;
        this.intervalSeconds = intervalSeconds;
        this.idleAfterSeconds = idleAfterSeconds;
        this.resetAfterSeconds = resetAfterSeconds;
        this.cycle = cycle;
        this.looks = looks;
    }

    public static PurpleTimePulseSettings current() {
        return current;
    }

    /** Called after the shared gate publishes newly accepted settings. */
    static void onSettingsReloaded() {
        String raw = PurpleCore.timePulseSettings();
        if (raw == null) return;
        try {
            JSONObject value = new JSONObject(raw);
            JSONArray levels = value.getJSONArray("levels");
            JSONArray pattern = value.getJSONArray("cycle");
            int interval = value.getInt("interval");
            int idle = value.getInt("idle_after");
            int reset = value.getInt("reset_after");
            if (interval <= 0 || idle <= 0 || reset <= 0 || pattern.length() == 0
                    || levels.length() != LEVELS.length) return;
            Look[] looks = new Look[LEVELS.length];
            for (int i = 0; i < looks.length; i++) {
                JSONObject look = levels.getJSONObject(i);
                looks[i] = new Look(Color.parseColor(look.getString("color")),
                        look.getDouble("strength"), look.getInt("breaths"));
            }
            Level[] cycle = new Level[pattern.length()];
            for (int i = 0; i < cycle.length; i++) {
                int index = pattern.getInt(i);
                if (index < 0 || index >= LEVELS.length) return;
                cycle[i] = LEVELS[index];
            }
            current = new PurpleTimePulseSettings(value.getBoolean("enabled"), value.getBoolean("label"),
                    interval, idle, reset, cycle, looks);
        } catch (JSONException | IllegalArgumentException ignored) {
            // Keep the last complete snapshot if native and Java disagree about its shape.
        }
    }

    public Level levelAt(long interval) {
        return cycle[PurpleTimePulseClock.cycleIndex(interval, cycle.length)];
    }

    public Look look(Level level) {
        return looks[level.ordinal()];
    }
}
