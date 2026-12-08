package org.telegram.ui;

import org.telegram.messenger.purple.PurpleRecordingDock;
import org.telegram.ui.Components.PurpleRoundBubble;

public final class RoundDockOpenCases {
    private static int checks;

    private static void check(boolean passed, String message) {
        checks++;
        if (!passed) throw new AssertionError(message);
    }

    private static final class Take {
        final ChatActivity.Layout layout = new ChatActivity.Layout();
        final ChatActivity home = new ChatActivity();
        final PurpleRoundRecording recorder = new PurpleRoundRecording(home);
        final long generation;

        Take(boolean away, boolean paused) {
            home.layout = layout;
            layout.stack.add(home);
            if (away) {
                layout.stack.add(new ChatActivity());
                layout.stack.add(new ChatActivity());
            }
            home.paused = away;
            home.instantCameraView.paused = paused;
            recorder.started();
            var state = PurpleRecordingDock.state;
            state.clear();
            state.begin(1, home.getClassGuid(), 9, 100, 25, false, false, 0);
            state.round = state.docked = PurpleRoundBubble.small = true;
            if (paused) state.pause(true, 3000);
            generation = state.generation;
            PurpleRecordingDock.owner = new PurpleRecordingDock.Host() {
                public long[] target() { return new long[]{1, 100, 25, 0, 9, 0}; }
                public boolean scheduled() { return false; }
                public void release() { }
                public boolean roundVisible() { return !home.isPaused(); }
                public boolean roundDocked() { return recorder.docked(); }
                public void roundOpen() { recorder.open(); }
                public void roundPreview() { recorder.preview(); }
            };
        }

        void checkUntouched(boolean paused) {
            var camera = home.instantCameraView;
            var state = PurpleRecordingDock.state;
            check(state.active() && state.generation == generation && !state.finishing, "same live generation");
            check(state.account == 1 && state.dialog == 100 && state.topic == 25, "same account, chat and topic");
            check(state.paused == paused && camera.paused == paused, "keeps pause state");
            check(state.duration(4000) == (paused ? 3000 : 4000), "keeps recording clock");
            check(camera.pauseCalls == 0 && camera.sendCalls == 0 && camera.discardCalls == 0,
                    "opening leaves capture controls untouched");
        }
    }

    public static void main(String[] args) {
        for (boolean paused : new boolean[]{false, true}) {
            Take same = new Take(false, paused);
            check(PurpleRecordingDock.shown(), "shows in the owning chat");
            PurpleRecordingDock.open(same.generation);
            check(!PurpleRoundBubble.small && same.layout.closes == 0, "expands in the existing chat");
            same.checkUntouched(paused);
        }

        Take away = new Take(true, true);
        check(PurpleRecordingDock.shown(), "shows a paused round away from its owner");
        PurpleRecordingDock.open(away.generation - 1);
        check(PurpleRoundBubble.small && away.layout.closes == 0, "stale tap cannot navigate");
        away.layout.transitioning = true;
        PurpleRecordingDock.open(away.generation);
        check(PurpleRoundBubble.small && away.layout.closes == 0, "tap during navigation leaves the stack alone");
        away.layout.transitioning = false;
        PurpleRecordingDock.open(away.generation);
        check(away.layout.getLastFragment() == away.home && away.layout.closes == 1, "returns to exact retained owner");
        check(!PurpleRoundBubble.small && !away.home.isPaused(), "expands in the resumed chat");
        away.checkUntouched(true);

        Take takes = new Take(false, false);
        Object[] preview = {7, new Object()};
        takes.recorder.ready(preview);
        takes.home.instantCameraView.paused = true;
        takes.recorder.resized(false);
        check(takes.home.chatActivityEnterView.preview != null, "paused expansion restores preview");
        takes.home.instantCameraView.paused = false;
        takes.recorder.resized(true);
        takes.recorder.resized(false);
        check(takes.home.chatActivityEnterView.preview == null, "active expansion ignores prior preview");
        takes.home.instantCameraView.paused = true;
        PurpleRecordingDock.state.transitioning = true;
        takes.recorder.resized(false);
        check(takes.home.chatActivityEnterView.preview == null, "pending pause does not restore an older preview");
        PurpleRecordingDock.state.transitioning = false;
        takes.recorder.ready(new Object[]{7, new Object(), "latest.mp4"});
        check("latest.mp4".equals(takes.home.chatActivityEnterView.preview[2]), "expanded camera restores newly prepared preview");

        Take destroyed = new Take(true, true);
        destroyed.home.isFinished = true;
        check(!PurpleRecordingDock.shown(), "a destroyed owner has no strip");
        PurpleRecordingDock.open(destroyed.generation);
        check(destroyed.layout.closes == 0 && PurpleRoundBubble.small, "a destroyed owner cannot reopen");
        check(PurpleRecordingDock.voiceOpens == 0, "rounds never create an alternate chat");

        Take voice = new Take(true, true);
        PurpleRecordingDock.state.round = false;
        PurpleRecordingDock.open(voice.generation);
        check(PurpleRecordingDock.voiceOpens == 1, "voice preserves its existing chat route");
        System.out.println("ROUND_DOCK_OPEN_CHECKS=" + checks);
    }
}
