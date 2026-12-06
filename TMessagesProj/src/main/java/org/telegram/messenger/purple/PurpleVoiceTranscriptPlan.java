package org.telegram.messenger.purple;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PurpleVoiceTranscriptPlan {
    private static final int MAX_TEXT_PARTS = 3;

    public final String caption;
    public final List<String> replies;
    public final String attachment;

    private PurpleVoiceTranscriptPlan(String caption, List<String> replies, String attachment) {
        this.caption = caption;
        this.replies = replies;
        this.attachment = attachment;
    }

    public static PurpleVoiceTranscriptPlan make(String text, int captionLimit, int messageLimit) {
        text = text.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) <= captionLimit) {
            return new PurpleVoiceTranscriptPlan(text, Collections.emptyList(), null);
        }

        final List<String> parts = new ArrayList<>();
        int start = 0;
        while (start < text.length() && parts.size() < MAX_TEXT_PARTS) {
            final int end = text.length() - start <= messageLimit
                ? text.length() : boundary(text, start, start + messageLimit);
            final String part = text.substring(start, end);
            if (part.trim().isEmpty()) {
                break;
            }
            parts.add(part);
            start = end;
        }
        return start == text.length()
            ? new PurpleVoiceTranscriptPlan(null, Collections.unmodifiableList(parts), null)
            : new PurpleVoiceTranscriptPlan(null, Collections.emptyList(), text);
    }

    private static int boundary(String text, int start, int end) {
        final int paragraph = text.lastIndexOf("\n\n", end - 2);
        if (paragraph > start) {
            return paragraph + 2;
        }
        final int line = text.lastIndexOf('\n', end - 1);
        if (line > start) {
            return line + 1;
        }
        final int space = text.lastIndexOf(' ', end - 1);
        if (space > start) {
            return space + 1;
        }
        return Character.isHighSurrogate(text.charAt(end - 1))
            && Character.isLowSurrogate(text.charAt(end)) ? end - 1 : end;
    }

    public int followups() {
        return attachment != null ? 1 : replies.size();
    }
}
