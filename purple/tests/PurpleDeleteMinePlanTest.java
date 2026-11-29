package org.telegram.messenger.purple;

import org.telegram.messenger.purple.PurpleDeleteMinePlan.Caption;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Kind;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Origin;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Replies;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Rules;
import org.telegram.messenger.purple.PurpleDeleteMinePlan.Traits;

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

        check(PurpleDeleteMinePlan.useFastPath(true, true, all, Rules.ALL_MESSAGES, 0), "supergroup admin uses fast path");
        check(!PurpleDeleteMinePlan.useFastPath(true, false, all, Rules.ALL_MESSAGES, 0), "supergroup member uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(false, true, all, Rules.ALL_MESSAGES, 0), "basic group admin uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, custom, Rules.ALL_MESSAGES, 0), "custom range uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, PurpleDeleteMinePlan.recent(now, 1), Rules.ALL_MESSAGES, 0), "rolling range uses batches");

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

        filtering(all);
        System.out.println("DELETE_MINE_CHECKS=" + checks);
    }

    private static void filtering(PurpleDeleteMinePlan.Range all) {
        int photosOrRounds = Kind.PHOTO.bit() | Kind.ROUND.bit();
        int writtenOrChannel = Origin.WRITTEN.bit() | Origin.CHANNEL.bit();
        Rules selected = new Rules(photosOrRounds, writtenOrChannel, Caption.WITHOUT, Replies.ONLY_NON_REPLIES, true);
        for (boolean content : new boolean[]{false, true}) {
            for (boolean origin : new boolean[]{false, true}) {
                for (boolean caption : new boolean[]{false, true}) {
                    for (boolean reply : new boolean[]{false, true}) {
                        for (boolean pinned : new boolean[]{false, true}) {
                            Traits item = new Traits(content ? Kind.ROUND.bit() : Kind.VIDEO.bit(),
                                    origin ? Origin.CHANNEL : Origin.PERSON, true, caption, reply, pinned);
                            check(PurpleDeleteMinePlan.matches(selected, item)
                                    == (content && origin && !caption && !reply && !pinned),
                                    "all active facets must match");
                        }
                    }
                }
            }
        }
        check(PurpleDeleteMinePlan.matches(selected,
                new Traits(Kind.PHOTO.bit(), Origin.WRITTEN, true, false, false, false)),
                "the alternate content and origin selections are included");

        Traits text = new Traits(Kind.TEXT.bit(), Origin.WRITTEN, false, false, false, false);
        Rules withoutCaption = new Rules(0, 0, Caption.WITHOUT, Replies.ANY, true);
        check(!PurpleDeleteMinePlan.matches(withoutCaption, text), "caption-only filtering requires media");
        Rules textOrPhoto = new Rules(Kind.TEXT.bit() | Kind.PHOTO.bit(), 0, Caption.WITHOUT, Replies.ANY, true);
        check(PurpleDeleteMinePlan.matches(textOrPhoto, text), "explicit text remains when media captions are filtered");

        Rules captionedPhotos = new Rules(Kind.PHOTO.bit(), 0, Caption.WITH, Replies.ANY, true);
        PurpleDeleteMinePlan.Page album = new PurpleDeleteMinePlan.Page(0, true);
        album.add(12, PurpleDeleteMinePlan.matches(captionedPhotos,
                new Traits(Kind.PHOTO.bit(), Origin.WRITTEN, true, true, false, false)));
        album.add(11, PurpleDeleteMinePlan.matches(captionedPhotos,
                new Traits(Kind.PHOTO.bit(), Origin.WRITTEN, true, false, false, false)));
        check(album.ids().equals(Arrays.asList(12)), "an album's other item stays when only its captioned item matches");

        check(PurpleDeleteMinePlan.classifyOrigin(false, Origin.UNKNOWN, false) == Origin.WRITTEN, "written message");
        check(PurpleDeleteMinePlan.classifyOrigin(true, Origin.CHANNEL, false) == Origin.CHANNEL, "channel forward");
        check(PurpleDeleteMinePlan.classifyOrigin(true, Origin.GROUP, false) == Origin.GROUP, "group forward");
        check(PurpleDeleteMinePlan.classifyOrigin(true, Origin.PERSON, false) == Origin.PERSON, "person or bot forward");
        check(PurpleDeleteMinePlan.classifyOrigin(true, Origin.UNKNOWN, true) == Origin.PERSON, "hidden-name forward");
        check(PurpleDeleteMinePlan.classifyOrigin(true, Origin.UNKNOWN, false) == Origin.UNKNOWN, "unresolved forward");

        check(!PurpleDeleteMinePlan.useFastPath(true, true, all, Rules.DEFAULT, 0), "pinned protection uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, all, Rules.ALL_MESSAGES, 15), "a topic uses batches");
        check(!PurpleDeleteMinePlan.useFastPath(true, true, all,
                new Rules(0, 0, Caption.ANY, Replies.ONLY_REPLIES, false), 0), "reply filters use batches");
        check(PurpleDeleteMinePlan.serverKind(captionedPhotos) == Kind.PHOTO, "one expressible kind narrows the request");
        check(PurpleDeleteMinePlan.serverKind(selected) == null, "several kinds require local filtering");
        check(PurpleDeleteMinePlan.serverKind(new Rules(Kind.POLL.bit(), 0, Caption.ANY, Replies.ANY, false)) == null,
                "a local-only kind requests the full candidate stream");
    }

    private static void check(boolean passed, String name) {
        if (!passed) {
            throw new AssertionError(name);
        }
        checks++;
    }
}
