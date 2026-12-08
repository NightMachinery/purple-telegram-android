"""Run the Camera2 pause and preview EGL methods over controlled surface loss."""
import os
import pathlib
import subprocess


def run(java, output, block):
    output.mkdir()
    egl = output / "android/opengl/EGL14.java"
    egl.parent.mkdir(parents=True)
    egl.write_text("""package android.opengl;

public final class EGL14 {
    public static final int EGL_NO_SURFACE = 0, EGL_BAD_CURRENT_SURFACE = 0x3007,
            EGL_BAD_NATIVE_WINDOW = 0x300B, EGL_BAD_SURFACE = 0x300D, EGL_CONTEXT_LOST = 0x300E;
    public static int current = 1, focusError, swapError, error, swaps;
    public static Runnable whileFocusing, whileSwapping;

    public static boolean eglMakeCurrent(int display, int drawSurface, int readSurface, int context) {
        if (drawSurface == 2) {
            if (whileFocusing != null) whileFocusing.run();
            if (focusError != 0) { error = focusError; return false; }
        }
        current = drawSurface;
        return true;
    }

    public static boolean eglSwapBuffers(int display, int surface) {
        swaps++;
        if (whileSwapping != null) whileSwapping.run();
        error = swapError;
        return error == 0;
    }

    public static int eglGetError() { return error; }
}""")
    processor = (java / "utils/recorder/round/RoundVideoGlProcessor.java").read_text()
    controller = (java / "utils/recorder/round/RoundVideoCameraController.java").read_text()
    assert "callback::onError,\n                () -> stopping" in controller
    stop = block(controller, "boolean stopSegment()")
    assert stop.index("stopping = true;") < stop.index("handler.post(") < stop.index("recorder.requestStop()")
    checks = output / "PreviewSurfaceCases.java"
    checks.write_text("""import android.opengl.EGL14;
import java.util.function.BooleanSupplier;

final class PreviewSurfaceCases {
    @interface NonNull {}
    static final class SurfaceTexture {}
    static final class Renderer { void renderPreview(int camera, float[] matrix, int width, int height) {} }
    static final class Diagnostics { void log(String message) {} }

    final Renderer overlayRenderer = new Renderer();
    final Diagnostics diagnostics = new Diagnostics();
    final int eglDisplay = 0, eglContext = 0, eglSurface = 1, previewEglSurface = 2,
            previewOutputWidth = 480, previewOutputHeight = 480;
    final float[] matrix = new float[16];
    boolean active = true;
    boolean stopping;
    int errors, callbacks, checks;
    final BooleanSupplier segmentStopping = () -> stopping;
    Runnable dualSwitchFrameListener;

    void reportError(Exception failure) { errors++; }
    void check(boolean passed, String message) {
        checks++;
        if (!passed) throw new AssertionError(message);
    }

""" + "\n".join(block(processor, signature) for signature in [
        "private void renderPreviewAndNotify(", "private void renderPreview(",
        "private void checkPreviewSurface(", "private void makeCurrent()"
    ]) + "\n" + block(controller, "public boolean onSurfaceTextureDestroyed(") + """

    void reset() {
        stopping = false;
        dualSwitchFrameListener = () -> callbacks++;
        EGL14.current = eglSurface;
        EGL14.focusError = EGL14.swapError = EGL14.swaps = 0;
        EGL14.whileFocusing = EGL14.whileSwapping = null;
    }

    void expectFailure(String prefix) {
        try {
            renderPreviewAndNotify(1, matrix);
            throw new AssertionError("preview failure was swallowed");
        } catch (IllegalStateException failure) {
            check(failure.getMessage().contains(prefix), "preserves fatal EGL error");
        }
    }

    void test() {
        reset();
        renderPreviewAndNotify(1, matrix);
        check(EGL14.swaps == 1 && callbacks == 1, "active preview draws and notifies");
        check(EGL14.current == eglSurface, "active preview restores encoder surface");

        reset();
        stopping = true;
        renderPreviewAndNotify(1, matrix);
        check(EGL14.swaps == 0 && callbacks == 1, "stop skips preview work and switch callback");

        reset();
        EGL14.whileSwapping = () -> stopping = true;
        EGL14.swapError = EGL14.EGL_BAD_SURFACE;
        renderPreviewAndNotify(1, matrix);
        check(EGL14.swaps == 1 && callbacks == 1, "lost in-flight preview swap is harmless during pause");
        check(EGL14.current == eglSurface, "encoder remains current after a lost preview");

        reset();
        EGL14.whileFocusing = () -> stopping = true;
        EGL14.focusError = EGL14.EGL_BAD_NATIVE_WINDOW;
        renderPreviewAndNotify(1, matrix);
        check(EGL14.swaps == 0 && EGL14.current == eglSurface, "lost preview before draw leaves encoder current");

        reset();
        EGL14.swapError = EGL14.EGL_BAD_SURFACE;
        expectFailure("swap preview EGL buffers: 0x300d");
        reset();
        EGL14.whileSwapping = () -> stopping = true;
        EGL14.swapError = EGL14.EGL_CONTEXT_LOST;
        expectFailure("swap preview EGL buffers: 0x300e");

        reset();
        check(onSurfaceTextureDestroyed(new SurfaceTexture()) && errors == 1, "active texture loss is still fatal");
        stopping = true;
        check(onSurfaceTextureDestroyed(new SurfaceTexture()) && errors == 1, "detaching during an active stop releases texture quietly");
        active = false;
        check(onSurfaceTextureDestroyed(new SurfaceTexture()) && errors == 1, "detaching after capture ends remains quiet");

        System.out.println("ROUND_PREVIEW_SURFACE_CHECKS=" + checks);
    }

    public static void main(String[] args) { new PreviewSurfaceCases().test(); }
}""")
    javac = pathlib.Path(os.environ["JAVA_HOME"]) / "bin/javac"
    policy = java / "messenger/purple/PurpleRoundPreviewOutput.java"
    subprocess.run([str(javac), "-d", str(output), str(egl), str(policy), str(checks)], check=True)
    subprocess.run([str(javac.with_name("java")), "-cp", str(output), "PreviewSurfaceCases"], check=True)
