package org.telegram.messenger.purple;

import java.util.List;

public final class PurpleVoiceTranscriptPlanCases {
    private static int checks;

    private static void check(boolean passed, String label) {
        if (!passed) {
            throw new AssertionError(label);
        }
        ++checks;
    }

    private static PurpleVoiceTranscriptPlan plan(String text, int caption, int message) {
        return PurpleVoiceTranscriptPlan.make(text, caption, message);
    }

    public static void main(String[] args) {
        check(plan(" \n\t ", 4, 8) == null, "empty transcript");
        PurpleVoiceTranscriptPlan result = plan("  a🙂bc \n", 4, 8);
        check(result.caption.equals("a🙂bc"), "caption limit counts code points");
        check(result.followups() == 0, "caption needs no follow-up");

        result = plan("first\n\nsecond\nthird word", 4, 12);
        check(result.caption == null, "over-limit transcript cannot be a caption");
        check(result.replies.equals(List.of("first\n\n", "second\n", "third word")), "paragraph and line boundaries");
        check(result.followups() == 3, "three text parts stay as replies");
        check(String.join("", result.replies).equals("first\n\nsecond\nthird word"), "parts keep all text");

        result = plan("abcd efgh ijkl", 4, 8);
        check(result.replies.equals(List.of("abcd ", "efgh ", "ijkl")), "prefer a space to a hard cut");

        result = plan("abc🙂defgh", 0, 4);
        check(result.replies.equals(List.of("abc", "🙂de", "fgh")), "never split a surrogate pair");
        check(plan("hello", 0, 8).replies.equals(List.of("hello")), "chat without captions");

        result = plan("0123456789abcdef", 2, 5);
        check(result.attachment.equals("0123456789abcdef"), "overflow uses the complete transcript file");
        check(result.replies.isEmpty() && result.followups() == 1, "file replaces replies");
        check(plan("a" + " ".repeat(20) + "b", 0, 5).attachment != null, "avoid whitespace-only replies");
        System.out.println("VOICE_TRANSCRIPT_PLAN_CHECKS=" + checks);
    }
}
