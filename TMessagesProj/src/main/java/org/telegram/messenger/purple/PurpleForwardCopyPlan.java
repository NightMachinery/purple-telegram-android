package org.telegram.messenger.purple;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides how messages from a chat that restricts forwarding become new
 * messages: which ones stay together as an album, where the sender's name goes
 * and which texts need a message of their own. Pure Java, so the host test
 * runs the production class.
 */
public final class PurpleForwardCopyPlan {
    /** Cannot be sent again: polls, payments, disappearing media and the like. */
    public static final int UNSUPPORTED = 0;
    public static final int TEXT = 1;
    /** Media with room for a caption. */
    public static final int CAPTION = 2;
    /** Stickers, round videos, contacts and places, which carry no text. */
    public static final int BARE = 3;
    /** A formatted article, whose text is a list of blocks. */
    public static final int RICH = 4;

    /** What stands between the name and the text. */
    public static final String NAME_END = ":\n";

    private PurpleForwardCopyPlan() {
    }

    public static final class Item {
        public final int kind;
        public final int textLength;

        public Item(int kind, int textLength) {
            this.kind = kind;
            this.textLength = textLength;
        }
    }

    /** One message, or one album, to send. */
    public static final class Unit {
        /** The name goes in a message of its own before the rest. */
        public boolean nameBefore;
        /** The item whose text or caption starts with the name, or -1. */
        public int nameAt = -1;
        /** Items whose text follows in a message of its own. */
        public boolean[] textAfter;
        /** Items that cannot be sent under these limits. */
        public boolean[] dropped;
    }

    /**
     * Splits a selection into runs that are sent together. {@code groups} holds
     * the album id of each message, 0 for none; only caption media form albums.
     * Returns the first index of each run.
     */
    public static List<Integer> starts(long[] groups, int[] kinds) {
        final List<Integer> result = new ArrayList<>();
        for (int i = 0; i < groups.length; i++) {
            final boolean joins = i > 0 && groups[i] != 0 && groups[i] == groups[i - 1]
                    && kinds[i] == CAPTION && kinds[i - 1] == CAPTION;
            if (!joins) {
                result.add(i);
            }
        }
        return result;
    }

    /**
     * Places the name (null for none) and the texts of one unit.
     * {@code extras} says whether a unit may take more messages than it has
     * items; it may not where each message costs Stars or slow mode applies.
     */
    public static Unit place(List<Item> items, String name, int textLimit, int captionLimit, boolean extras) {
        final Unit unit = new Unit();
        final int count = items.size();
        unit.textAfter = new boolean[count];
        unit.dropped = new boolean[count];
        int first = -1;
        int captioned = -1;
        for (int i = 0; i < count; i++) {
            final Item item = items.get(i);
            if (item.kind == CAPTION && item.textLength > captionLimit) {
                unit.textAfter[i] = extras;
                unit.dropped[i] = !extras;
            }
            if (item.kind == UNSUPPORTED) {
                unit.dropped[i] = true;
            }
            if (unit.dropped[i]) {
                continue;
            }
            if (first < 0) {
                first = i;
            }
            if (captioned < 0 && item.textLength > 0 && !unit.textAfter[i]) {
                captioned = i;
            }
        }
        if (name == null || name.isEmpty() || first < 0) {
            return unit;
        }
        // An album shows its caption under the whole album only when a single
        // item has one, so the name joins the caption that is already there.
        final int holder = captioned >= 0 ? captioned : first;
        final Item item = items.get(holder);
        final int used = unit.textAfter[holder] ? 0 : item.textLength;
        final int needed = name.length() + NAME_END.length() + used;
        final boolean fits = item.kind == RICH
                || item.kind == TEXT && needed <= textLimit
                || item.kind == CAPTION && needed <= captionLimit;
        if (fits) {
            unit.nameAt = holder;
        } else {
            unit.nameBefore = extras;
        }
        return unit;
    }
}
