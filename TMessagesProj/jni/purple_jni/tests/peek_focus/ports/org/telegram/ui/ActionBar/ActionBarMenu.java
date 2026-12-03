package org.telegram.ui.ActionBar;

import android.view.View;
import java.util.ArrayList;

public class ActionBarMenu extends View {
    private final ArrayList<View> children = new ArrayList<>();
    public ActionBarMenuItem last;

    public ActionBarMenuItem addItem(int id, CharSequence text) {
        last = new ActionBarMenuItem();
        children.add(last);
        return last;
    }

    public ActionBarMenuItem addItem(int id, int icon) {
        last = new ActionBarMenuItem();
        last.icon = icon;
        children.add(last);
        return last;
    }

    public int getChildCount() {
        return children.size();
    }

    public View getChildAt(int index) {
        return children.get(index);
    }
}
