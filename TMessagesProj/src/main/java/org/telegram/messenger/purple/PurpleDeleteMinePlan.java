package org.telegram.messenger.purple;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

final class PurpleDeleteMinePlan {
    static final int BATCH_SIZE = 100;
    static final Range ALL_TIME = new Range(0, 0);

    static final class Range {
        final int minDate;
        final int maxDate;

        Range(int minDate, int maxDate) {
            this.minDate = minDate;
            this.maxDate = maxDate;
        }

        boolean isAllTime() {
            return minDate == 0 && maxDate == 0;
        }

        boolean includes(int date) {
            return date > minDate && (maxDate == 0 || date < maxDate);
        }
    }

    static Range recent(int now, int days) {
        return new Range(Math.max(0, now - days * 86400 - 1), now + 1);
    }

    static Range custom(LocalDate from, LocalDate to, ZoneId zone) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("End date precedes start date");
        }
        return new Range(Math.toIntExact(from.atStartOfDay(zone).toEpochSecond() - 1),
                Math.toIntExact(to.plusDays(1).atStartOfDay(zone).toEpochSecond()));
    }

    static final int PREVIEW_LIMIT = 100;

    enum Kind {
        TEXT, PHOTO, VIDEO, ROUND, VOICE, MUSIC, FILE, GIF, STICKER, POLL, LOCATION, CONTACT, LINK;

        int bit() {
            return 1 << ordinal();
        }
    }

    enum Origin {
        WRITTEN, CHANNEL, PERSON, GROUP, UNKNOWN;

        int bit() {
            return 1 << ordinal();
        }
    }

    enum Caption { ANY, WITH, WITHOUT }
    enum Replies { ANY, ONLY_REPLIES, ONLY_NON_REPLIES }

    static final class Rules {
        static final Rules DEFAULT = new Rules(0, 0, Caption.ANY, Replies.ANY, true);
        static final Rules ALL_MESSAGES = new Rules(0, 0, Caption.ANY, Replies.ANY, false);

        final int content;
        final int origins;
        final Caption caption;
        final Replies replies;
        final boolean keepPinned;

        Rules(int content, int origins, Caption caption, Replies replies, boolean keepPinned) {
            this.content = content & ((1 << Kind.values().length) - 1);
            this.origins = origins & (Origin.UNKNOWN.bit() - 1);
            this.caption = caption;
            this.replies = replies;
            this.keepPinned = keepPinned;
        }

        boolean unfiltered() {
            return content == 0 && origins == 0 && caption == Caption.ANY && replies == Replies.ANY && !keepPinned;
        }
    }

    static final class Traits {
        final int content;
        final Origin origin;
        final boolean media;
        final boolean captioned;
        final boolean reply;
        final boolean pinned;

        Traits(int content, Origin origin, boolean media, boolean captioned, boolean reply, boolean pinned) {
            this.content = content;
            this.origin = origin;
            this.media = media;
            this.captioned = captioned;
            this.reply = reply;
            this.pinned = pinned;
        }
    }

    static Origin classifyOrigin(boolean forwarded, Origin resolvedPeer, boolean hiddenName) {
        if (!forwarded) {
            return Origin.WRITTEN;
        }
        return resolvedPeer == Origin.UNKNOWN && hiddenName ? Origin.PERSON : resolvedPeer;
    }

    static boolean matches(Rules rules, Traits item) {
        boolean explicitContent = (rules.content & item.content) != 0;
        boolean captionMatches = rules.caption == Caption.ANY
                || (item.media ? item.captioned == (rules.caption == Caption.WITH) : explicitContent);
        return (rules.content == 0 || explicitContent)
                && (rules.origins == 0 || (rules.origins & item.origin.bit()) != 0)
                && captionMatches
                && (rules.replies == Replies.ANY || item.reply == (rules.replies == Replies.ONLY_REPLIES))
                && (!rules.keepPinned || !item.pinned);
    }

    static Kind serverKind(Rules rules) {
        if (Integer.bitCount(rules.content) != 1) {
            return null;
        }
        Kind selected = Kind.values()[Integer.numberOfTrailingZeros(rules.content)];
        switch (selected) {
            case PHOTO: case VIDEO: case ROUND: case VOICE: case MUSIC: case FILE: case GIF: case LINK:
                return selected;
            default:
                return null;
        }
    }

    static boolean useFastPath(boolean supergroup, boolean canDeleteMessages, Range range, Rules rules, int topicId) {
        return supergroup && canDeleteMessages && range.isAllTime() && rules.unfiltered() && topicId == 0;
    }

    static final class Page {
        private final int before;
        private final boolean complete;
        private final LinkedHashSet<Integer> eligible = new LinkedHashSet<>();
        private int oldest;
        private int newest;

        Page(int before, boolean complete) {
            this.before = before;
            this.complete = complete;
        }

        boolean add(int id, boolean include) {
            if (id <= 0 || before != 0 && id >= before) {
                return false;
            }
            oldest = oldest == 0 ? id : Math.min(oldest, id);
            newest = Math.max(newest, id);
            return include && eligible.add(id);
        }

        int newest() {
            return newest;
        }

        int nextOffset() {
            return complete ? 0 : oldest;
        }

        int size() {
            return eligible.size();
        }

        ArrayList<Integer> ids() {
            return new ArrayList<>(eligible);
        }
    }

    static final class Batches {
        private final ArrayDeque<ArrayList<Integer>> pending = new ArrayDeque<>();

        void add(List<Integer> ids) {
            for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
                pending.add(new ArrayList<>(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))));
            }
        }

        ArrayList<Integer> next() {
            return pending.poll();
        }

        void bisect(ArrayList<Integer> ids) {
            if (ids.size() > 1) {
                int middle = ids.size() / 2;
                pending.addFirst(new ArrayList<>(ids.subList(middle, ids.size())));
                pending.addFirst(new ArrayList<>(ids.subList(0, middle)));
            }
        }
    }

    private PurpleDeleteMinePlan() {}
}
