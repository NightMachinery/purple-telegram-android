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

    static boolean useFastPath(boolean supergroup, boolean canDeleteMessages, Range range) {
        return supergroup && canDeleteMessages && range.isAllTime();
    }

    static final class Page {
        private final int before;
        private final boolean complete;
        private final LinkedHashSet<Integer> eligible = new LinkedHashSet<>();
        private int oldest;

        Page(int before, boolean complete) {
            this.before = before;
            this.complete = complete;
        }

        void add(int id, boolean include) {
            if (id <= 0 || before != 0 && id >= before) {
                return;
            }
            oldest = oldest == 0 ? id : Math.min(oldest, id);
            if (include) {
                eligible.add(id);
            }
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
