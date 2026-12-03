package org.telegram.ui;

import android.view.View;

import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;

public final class HeaderLayoutCases {
    private static int checks;

    private static void check(boolean condition, String reason) {
        if (!condition) {
            throw new AssertionError(reason);
        }
        ++checks;
    }

    private static ActionBarMenuItem item(ActionBarMenu menu, int id, int left, int width) {
        ActionBarMenuItem item = menu.addItem(id, "");
        item.setTranslationX(left);
        item.width = width;
        return item;
    }

    public static void main(String[] args) {
        ActionBarMenu menu = new ActionBarMenu();
        ActionBarMenuItem search = item(menu, 0, 0, 48);
        ActionBarMenuItem lock = item(menu, 1, 48, 48);
        ActionBarMenuItem peek = item(menu, 2, 110, 66);
        item(menu, 3, 190, 48);
        menu.setTranslationX(147);

        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 147,
                "wide text item margins count through the rendered menu position");
        search.setAlpha(0.1f);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 147,
                "fading search still occupies its slot");
        search.setAlpha(0);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 195,
                "fully transparent search leaves the lock as the boundary");
        lock.setVisibility(View.GONE);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 257,
                "hidden lock leaves the next visible item as the boundary");
        peek.setVisibility(View.GONE);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 337,
                "hidden Peek and lock leave the overflow as the boundary");
        search.setAlpha(1);
        search.setTranslationX(-5);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 142,
                "child translations and negative margins can precede the menu origin");
        menu.setVisibility(View.GONE);
        check(PurpleDialogsHeaderLayout.menuLeft(menu, 390) == 390,
                "a hidden menu leaves the full title area");
        check(PurpleDialogsHeaderLayout.menuLeft(null, 390) == 390,
                "a missing menu leaves the full title area");

        check(PurpleDialogsHeaderLayout.titleWidth(390, 72, 238, -5, 4, 16, false) == 55,
                "title width accounts for its origin, menu width and both translations");
        check(PurpleDialogsHeaderLayout.titleWidth(390, 18, 96, -5, 4, 16, true) == 148,
                "centered titles reserve the larger side on both sides");
        check(PurpleDialogsHeaderLayout.titleWidth(220, 100, 146, -5, 4, 16, false) == 0,
                "a crowded title has no negative measure size");
        check(PurpleDialogsHeaderLayout.titleWidth(390, 100, 0, 0, 4, 16, false) == 270,
                "community avatar offset is included with no menu");

        View logo = new View();
        logo.width = 90;
        View status = new View();
        status.width = 40;
        PurpleDialogsHeaderLayout.layoutBrand(logo, status, 65, 250, 4, true);
        check(logo.getScaleX() == 1 && status.getX() == 151,
                "roomy layout retains the stock logo and status placement");
        PurpleDialogsHeaderLayout.layoutBrand(logo, status, 65, 147, 4, true);
        check(logo.getScaleX() < 1 && logo.getScaleX() == status.getScaleY()
                        && status.getX() + status.width * status.getScaleX() <= 147.01f,
                "constrained logo and status fit as one group before the search slot");
        PurpleDialogsHeaderLayout.layoutBrand(logo, status, 65, 157, 4, false);
        check(logo.getScaleX() == 1, "an empty status uses no logo width");
        PurpleDialogsHeaderLayout.layoutBrand(logo, status, 65, 63, 4, true);
        check(logo.getScaleX() == 0 && status.getScaleX() == 0,
                "a menu wider than the title region leaves no brand to draw");
        System.out.println("HEADER_LAYOUT_CHECKS=" + checks);
    }
}
