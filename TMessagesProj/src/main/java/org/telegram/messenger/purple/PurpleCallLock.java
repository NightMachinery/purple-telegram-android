package org.telegram.messenger.purple;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.voip.VoIPService;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public final class PurpleCallLock {
    private static final Set<Runnable> autoLockTimers =
        Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile VoIPService activeCall;

    private PurpleCallLock() {
    }

    public static boolean isActive() {
        return activeCall != null;
    }

    public static void scheduleAutoLock(Runnable timer) {
        autoLockTimers.add(timer);
        if (!isActive()) {
            schedule(timer);
        }
    }

    public static void onCallStateChanged(VoIPService service, int state) {
        if (service != VoIPService.getSharedInstance()) {
            return;
        }
        if (state == VoIPService.STATE_ESTABLISHED) {
            if (activeCall != service) {
                activeCall = service;
                autoLockTimers.forEach(AndroidUtilities::cancelRunOnUIThread);
            }
        } else if (activeCall == service && state != VoIPService.STATE_RECONNECTING) {
            activeCall = null;
            int now = (int) (SystemClock.elapsedRealtime() / 1000);
            if (SharedConfig.lastPauseTime > 0 && SharedConfig.lastPauseTime <= now
                    && !SharedConfig.passcodeHash.isEmpty()
                    && !SharedConfig.appLocked && SharedConfig.autoLockIn != 0) {
                SharedConfig.lastPauseTime = now;
                SharedConfig.saveConfig();
                autoLockTimers.forEach(PurpleCallLock::schedule);
            }
        }
    }

    private static void schedule(Runnable timer) {
        AndroidUtilities.runOnUIThread(timer, SharedConfig.autoLockIn * 1000L + 1000);
    }
}
