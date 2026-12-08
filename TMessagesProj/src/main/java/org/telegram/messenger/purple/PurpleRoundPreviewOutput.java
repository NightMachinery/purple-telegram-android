package org.telegram.messenger.purple;

import android.opengl.EGL14;

public final class PurpleRoundPreviewOutput {
    private PurpleRoundPreviewOutput() { }

    public static boolean lostDuringStop(boolean stopping, int error) {
        return stopping && (error == EGL14.EGL_BAD_SURFACE
                || error == EGL14.EGL_BAD_CURRENT_SURFACE
                || error == EGL14.EGL_BAD_NATIVE_WINDOW);
    }
}
