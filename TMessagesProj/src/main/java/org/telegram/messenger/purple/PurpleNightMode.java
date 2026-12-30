package org.telegram.messenger.purple;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;

/**
 * Adaptive auto-night mode that also follows the system: while the system is in dark mode the night theme stays on,
 * however bright the room is. In system light mode the light sensor decides, as upstream has it. The switch is on by
 * default, belongs to this device like the rest of the auto-night settings, and is offered where upstream offers
 * System Default (Android 10 and later).
 */
public final class PurpleNightMode {
    private static final String FILE = "purple_night_mode";
    private static final String KEY = "adaptive_follows_system_dark";
    private static Boolean follows, seenSystemDark;

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean supported() {
        return Build.VERSION.SDK_INT >= 29;
    }

    private static boolean follows() {
        if (follows == null) {
            follows = preferences().getBoolean(KEY, true);
        }
        return follows;
    }

    private static boolean adaptiveFollows() {
        return Theme.selectedAutoNightType == Theme.AUTO_NIGHT_TYPE_AUTOMATIC && supported() && follows();
    }

    private static boolean systemDark() {
        final int mode = ApplicationLoader.applicationContext.getResources().getConfiguration().uiMode;
        return (mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The theme to apply when upstream asks for {@code night}: every switch, the light sensor's included, passes here. */
    public static boolean night(boolean night) {
        return night || adaptiveFollows() && systemDark();
    }

    /** Whether a change of the system's dark mode can change the theme. */
    public static boolean watchesSystem() {
        return Theme.selectedAutoNightType == Theme.AUTO_NIGHT_TYPE_SYSTEM || adaptiveFollows();
    }

    /**
     * Whether the system's dark mode changed since the last call, or this is the first, and Adaptive has to answer now. The light sensor
     * delays its switches by up to 12 seconds, and while one is pending upstream leaves every other check unanswered;
     * a forced check drops the pending switch and goes by the sensor's last reading.
     */
    public static boolean systemChanged() {
        final boolean dark = systemDark();
        final boolean changed = seenSystemDark == null || seenSystemDark != dark;
        seenSystemDark = dark;
        return changed && adaptiveFollows();
    }

    /** How many rows the Adaptive section has: upstream's three, and the switch where it is offered. */
    public static int adaptiveRows() {
        return supported() ? 4 : 3;
    }

    public static void bind(TextCheckCell cell) {
        cell.setTextAndValueAndCheck(LocaleController.getString(R.string.PurpleNightFollowSystem),
            LocaleController.getString(R.string.PurpleNightFollowSystemInfo), follows(), true, false);
    }

    public static void toggle(TextCheckCell cell) {
        follows = !follows();
        preferences().edit().putBoolean(KEY, follows).apply();
        cell.setChecked(follows);
        Theme.checkAutoNightThemeConditions(true);
    }

    private PurpleNightMode() {
    }
}
