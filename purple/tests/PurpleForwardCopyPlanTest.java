package org.telegram.messenger.purple;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.telegram.messenger.purple.PurpleForwardCopyPlan.*;

public final class PurpleForwardCopyPlanTest {
    private static int checks;
    private static int failures;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAILED: " + what);
        }
    }

    private static List<Item> items(int... kindAndLength) {
        final List<Item> result = new ArrayList<>();
        for (int i = 0; i < kindAndLength.length; i += 2) {
            result.add(new Item(kindAndLength[i], kindAndLength[i + 1]));
        }
        return result;
    }

    private static Unit place(List<Item> items, String name) {
        return PurpleForwardCopyPlan.place(items, name, 40, 20, true);
    }

    private static Unit strict(List<Item> items, String name) {
        return PurpleForwardCopyPlan.place(items, name, 40, 20, false);
    }

    public static void main(String[] args) {
        // Albums: consecutive caption media of the same group.
        check(starts(new long[]{0, 0, 0}, new int[]{TEXT, TEXT, CAPTION}).equals(Arrays.asList(0, 1, 2)), "no groups");
        check(starts(new long[]{7, 7, 0, 7}, new int[]{CAPTION, CAPTION, TEXT, CAPTION}).equals(Arrays.asList(0, 2, 3)), "a group broken by text");
        check(starts(new long[]{7, 7, 8, 8}, new int[]{CAPTION, CAPTION, CAPTION, CAPTION}).equals(Arrays.asList(0, 2)), "two albums");
        check(starts(new long[]{7, 7}, new int[]{UNSUPPORTED, CAPTION}).equals(Arrays.asList(0, 1)), "an unsupported neighbour does not join");
        check(starts(new long[0], new int[0]).isEmpty(), "empty selection");

        // Text: "Ali:\n" takes five of the forty characters.
        Unit unit = place(items(TEXT, 35), "Ali");
        check(unit.nameAt == 0 && !unit.nameBefore, "text at the limit keeps the name inline");
        unit = place(items(TEXT, 36), "Ali");
        check(unit.nameAt == -1 && unit.nameBefore, "a longer text sends the name first");
        check(!unit.dropped[0] && !unit.textAfter[0], "the long text itself is still sent whole");
        unit = strict(items(TEXT, 36), "Ali");
        check(unit.nameAt == -1 && !unit.nameBefore && !unit.dropped[0], "without extras the name is left out, not the text");
        unit = place(items(TEXT, 10), null);
        check(unit.nameAt == -1 && !unit.nameBefore, "hidden names add nothing");
        unit = place(items(TEXT, 10), "");
        check(unit.nameAt == -1 && !unit.nameBefore, "an empty name adds nothing");

        // Media.
        unit = place(items(CAPTION, 0), "Ali");
        check(unit.nameAt == 0 && !unit.textAfter[0], "media without a caption gets the name as its caption");
        unit = place(items(CAPTION, 15), "Ali");
        check(unit.nameAt == 0, "caption at the limit");
        unit = place(items(CAPTION, 16), "Ali");
        check(unit.nameAt == -1 && unit.nameBefore && !unit.textAfter[0], "caption fits only without the name");
        unit = place(items(CAPTION, 21), "Ali");
        check(unit.nameAt == 0 && unit.textAfter[0] && !unit.nameBefore, "a caption over the limit follows as text");
        unit = strict(items(CAPTION, 21), "Ali");
        check(unit.dropped[0] && unit.nameAt == -1 && !unit.nameBefore, "without extras an oversized caption drops the item");
        unit = place(items(BARE, 0), "Ali");
        check(unit.nameBefore && unit.nameAt == -1, "a sticker is introduced by the name");
        unit = strict(items(BARE, 0), "Ali");
        check(!unit.nameBefore && !unit.dropped[0], "without extras a sticker goes alone");
        unit = place(items(RICH, 9000), "Ali");
        check(unit.nameAt == 0 && !unit.nameBefore, "an article takes the name as a block");

        // Albums.
        unit = place(items(CAPTION, 0, CAPTION, 5, CAPTION, 0), "Ali");
        check(unit.nameAt == 1, "the name joins the album's only caption");
        unit = place(items(CAPTION, 0, CAPTION, 0), "Ali");
        check(unit.nameAt == 0, "an album without a caption gets the name on its first item");
        unit = place(items(CAPTION, 30, CAPTION, 5), "Ali");
        check(unit.textAfter[0] && !unit.textAfter[1] && unit.nameAt == 1, "an oversized caption does not take the name");
        unit = strict(items(CAPTION, 30, CAPTION, 0), "Ali");
        check(unit.dropped[0] && !unit.dropped[1] && unit.nameAt == 1, "the rest of an album survives a dropped item");
        unit = place(items(UNSUPPORTED, 0), "Ali");
        check(unit.dropped[0] && unit.nameAt == -1 && !unit.nameBefore, "nothing is said about an unsupported message");

        System.out.println("FORWARD_COPIES_CHECKS=" + checks);
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) {
            System.exit(1);
        }
    }
}
