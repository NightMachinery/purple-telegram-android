package org.telegram.messenger.purple;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;

public final class PurpleDeleteMinePlanTest {
    private static int checks;

    public static void main(String[] args) {
        PurpleDeleteMinePlan.Range all = PurpleDeleteMinePlan.ALL_TIME;
        check(all.minDate == 0 && all.maxDate == 0, "All time sends no dates");
        check(all.includes(1) && all.includes(Integer.MAX_VALUE), "All time includes Telegram timestamps");

        int now = 1_800_000_000;
        for (int days : new int[]{1, 7, 30}) {
            PurpleDeleteMinePlan.Range recent = PurpleDeleteMinePlan.recent(now, days);
            int start = now - days * 86400;
            check(recent.includes(start) && recent.includes(now), "rolling " + days + " days, inclusive");
            check(!recent.includes(start - 1) && !recent.includes(now + 1), "rolling " + days + " days, outside");
        }

        ZoneId zone = ZoneId.of("America/Los_Angeles");
        LocalDate spring = LocalDate.of(2026, 3, 8);
        PurpleDeleteMinePlan.Range custom = PurpleDeleteMinePlan.custom(spring, spring, zone);
        check(custom.maxDate - custom.minDate - 1 == 23 * 3600, "spring DST day is 23 hours");
        check(custom.minDate + 1 == spring.atStartOfDay(zone).toEpochSecond(), "lower bound is local midnight");
        check(!custom.includes(custom.minDate) && custom.includes(custom.minDate + 1), "start date inclusive");
        check(custom.includes(custom.maxDate - 1) && !custom.includes(custom.maxDate), "end date inclusive");
        LocalDate fall = LocalDate.of(2026, 11, 1);
        PurpleDeleteMinePlan.Range longer = PurpleDeleteMinePlan.custom(fall, fall.plusDays(1), zone);
        check(longer.maxDate - longer.minDate - 1 == 49 * 3600, "two days over autumn DST are 49 hours");
        try {
            PurpleDeleteMinePlan.custom(fall, spring, zone);
            throw new AssertionError("backwards range accepted");
        } catch (IllegalArgumentException expected) {
            checks++;
        }

        check(PurpleDeleteMinePlan.useFastPath(true, true, all), "supergroup admin uses fast path");
        check(!PurpleDeleteMinePlan.useFastPath(true, false, all), "supergroup member uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(false, true, all), "basic group admin uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, custom), "custom range uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, PurpleDeleteMinePlan.recent(now, 1)), "rolling range uses batches");

        PurpleDeleteMinePlan.Page page = new PurpleDeleteMinePlan.Page(0, false);
        page.add(6, true);
        page.add(5, false); // Service message
        page.add(4, true);
        page.add(4, true);
        page.add(3, false); // Service message at the page boundary
        check(page.size() == 2, "counts only eligible unique messages");
        check(page.ids().equals(Arrays.asList(6, 4)), "deletion uses the same filtered IDs");
        check(page.nextOffset() == 3, "service messages can advance the search cursor");

        PurpleDeleteMinePlan.Page older = new PurpleDeleteMinePlan.Page(3, false);
        older.add(4, true);
        older.add(3, true);
        older.add(2, false);
        older.add(-1, true);
        check(older.size() == 0, "drops repeated, service and invalid IDs on later pages");
        check(older.nextOffset() == 2, "a service-only page does not stop the scan");
        PurpleDeleteMinePlan.Page last = new PurpleDeleteMinePlan.Page(0, true);
        last.add(1, true);
        check(last.size() == 1 && last.nextOffset() == 0, "counts a complete response without paging");
        check(new PurpleDeleteMinePlan.Page(2, false).nextOffset() == 0, "empty response ends pagination");

        PurpleDeleteMinePlan.Batches batches = new PurpleDeleteMinePlan.Batches();
        ArrayList<Integer> ids = new ArrayList<>();
        for (int i = 205; i > 0; i--) {
            ids.add(i);
        }
        batches.add(ids);
        ArrayList<Integer> first = batches.next();
        check(first.equals(ids.subList(0, 100)), "first batch is newest 100");
        batches.bisect(first);
        check(batches.next().equals(ids.subList(0, 50)), "retries newest half first");
        check(batches.next().equals(ids.subList(50, 100)), "retries older half");
        check(batches.next().equals(ids.subList(100, 200)), "second batch holds 100");
        check(batches.next().equals(ids.subList(200, 205)), "last batch has remaining five");
        check(batches.next() == null, "all batches consumed");

        batches.add(Arrays.asList(3, 2, 1));
        batches.bisect(batches.next());
        ArrayList<Integer> invalid = batches.next();
        check(invalid.equals(Arrays.asList(3)), "isolated invalid message");
        batches.bisect(invalid);
        check(batches.next().equals(Arrays.asList(2, 1)) && batches.next() == null, "skips lone invalid ID");

        System.out.println("DELETE_MINE_CHECKS=" + checks);
    }

    private static void check(boolean passed, String name) {
        if (!passed) {
            throw new AssertionError(name);
        }
        checks++;
    }
}
