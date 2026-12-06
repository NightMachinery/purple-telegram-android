package org.telegram.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.purple.PurpleScreenTime;
import org.telegram.messenger.purple.PurpleTimePulseClock;
import org.telegram.messenger.purple.PurpleTimePulseSettings;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import static org.telegram.messenger.LocaleController.formatString;

/** Drives the active-use reminder in the current Purple window. */
final class PurpleTimePulse {
    private static final long CHECK_MS = 250;
    private static final long TOUCH_SAMPLE_MS = 125;
    private static final Set<View> COVERS = Collections.newSetFromMap(new WeakHashMap<>());
    private static WeakReference<PurpleTimePulse> current = new WeakReference<>(null);

    private final Activity activity;
    private final PurpleTimePulseClock clock = new PurpleTimePulseClock();
    private final Runnable tick = this::update;
    private final Runnable clearGlow = this::hideGlow;
    private final ViewTreeObserver.OnWindowFocusChangeListener focusChanged = focused -> update();
    private final ViewTreeObserver.OnGlobalLayoutListener layoutChanged = this::onLayoutChanged;
    private final BroadcastReceiver displayChanged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            update();
        }
    };

    private View decor;
    private PowerManager power;
    private KeyguardManager keyguard;
    private boolean permitted;
    private PurpleTimePulseGlow glow;

    PurpleTimePulse(Activity activity) {
        this.activity = activity;
    }

    /** Registers an existing chat privacy or budget cover as an input barrier. */
    static void observeCover(View cover) {
        COVERS.add(cover);
    }

    void resume() {
        if (decor != null) return;
        decor = activity.getWindow().getDecorView();
        power = (PowerManager) activity.getSystemService(Context.POWER_SERVICE);
        keyguard = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
        decor.getViewTreeObserver().addOnWindowFocusChangeListener(focusChanged);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(layoutChanged);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        ContextCompat.registerReceiver(activity, displayChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        current = new WeakReference<>(this);
        update();
    }

    void pause() {
        if (decor == null) return;
        activity.unregisterReceiver(displayChanged);
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnWindowFocusChangeListener(focusChanged);
            observer.removeOnGlobalLayoutListener(layoutChanged);
        }
        AndroidUtilities.cancelRunOnUIThread(tick);
        hideGlow();
        decor = null;
        if (current.get() == this) current.clear();
        sample(SystemClock.elapsedRealtime(), false, PurpleTimePulseSettings.current());
    }

    void touch(MotionEvent event) {
        switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
        case MotionEvent.ACTION_MOVE:
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_POINTER_DOWN:
            final long now = SystemClock.elapsedRealtime();
            final long last = PurpleScreenTime.lastForegroundTouch();
            if (last >= 0 && now - last < TOUCH_SAMPLE_MS) return;
            if (isPermitted()) {
                PurpleScreenTime.recordForegroundTouch(now);
                update();
            }
            break;
        default:
            break;
        }
    }

    private boolean covered() {
        if (decor == null) return false;
        for (View cover : COVERS) {
            if (cover.getRootView() == decor && cover.isShown() && cover.getWidth() > 0) return true;
        }
        return false;
    }

    private boolean isPermitted() {
        if (decor == null || !decor.hasWindowFocus()) return false;
        return PurpleTimePulseClock.permits(PurpleScreenTime.inForeground(), power != null && power.isInteractive(),
                decor.isShown(), SharedConfig.appLocked || SharedConfig.isWaitingForPasscodeEnter
                        || keyguard != null && keyguard.isKeyguardLocked(), covered());
    }

    private void update() {
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (decor == null) return;
        final PurpleTimePulseSettings settings = PurpleTimePulseSettings.current();
        final boolean allowed = isPermitted();
        final long completed = sample(SystemClock.elapsedRealtime(), allowed, settings);
        if (!allowed || !settings.enabled && glow != null && !glow.preview) {
            hideGlow();
        }
        if (completed != 0) {
            show(settings, settings.levelAt(completed), completed, false);
        }
        AndroidUtilities.runOnUIThread(tick, CHECK_MS);
    }

    private long sample(long now, boolean allowed, PurpleTimePulseSettings settings) {
        permitted = allowed;
        return clock.sample(now, allowed && settings.enabled, PurpleScreenTime.lastForegroundTouch(),
                settings.intervalSeconds * 1000L, settings.idleAfterSeconds * 1000L,
                settings.resetAfterSeconds * 1000L);
    }

    private void onLayoutChanged() {
        if (permitted != isPermitted()) update();
        if (decor != null && glow != null) {
            glow.setBounds(0, 0, decor.getWidth(), decor.getHeight());
        }
    }

    static void preview(Activity activity, PurpleTimePulseSettings.Level level) {
        final PurpleTimePulse pulse = current.get();
        if (pulse != null && pulse.activity == activity && pulse.isPermitted()) {
            final long[] intervals = {1, 2, 6};
            pulse.show(PurpleTimePulseSettings.current(), level, intervals[level.ordinal()], true);
        }
    }

    private void show(PurpleTimePulseSettings settings, PurpleTimePulseSettings.Level level,
                      long intervals, boolean preview) {
        if (decor == null || !isPermitted()) return;
        hideGlow();
        final boolean reducedMotion = Build.VERSION.SDK_INT >= 26
                ? !ValueAnimator.areAnimatorsEnabled()
                : Settings.Global.getFloat(activity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        final long seconds = intervals * settings.intervalSeconds;
        final String label = !settings.label ? null : seconds < 60
                ? formatString(R.string.PurpleTimePulseSeconds, seconds)
                : formatString(R.string.PurpleTimePulseMinutes, seconds / 60);
        glow = new PurpleTimePulseGlow(settings.look(level), settings.appearance, label, reducedMotion, preview,
                () -> permitted && !SharedConfig.appLocked && !SharedConfig.isWaitingForPasscodeEnter && !covered());
        glow.setBounds(0, 0, decor.getWidth(), decor.getHeight());
        decor.getOverlay().add(glow);
        AndroidUtilities.runOnUIThread(clearGlow, glow.durationMillis());
    }

    private void hideGlow() {
        AndroidUtilities.cancelRunOnUIThread(clearGlow);
        if (glow != null) {
            glow.stop();
            if (decor != null) decor.getOverlay().remove(glow);
            glow = null;
        }
    }
}
