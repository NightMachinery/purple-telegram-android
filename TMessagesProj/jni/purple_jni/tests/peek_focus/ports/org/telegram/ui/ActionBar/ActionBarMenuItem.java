package org.telegram.ui.ActionBar;

public class ActionBarMenuItem extends android.view.View {
    public int icon;
    public CharSequence contentDescription;
    public CharSequence tooltip;

    public void setContentDescription(CharSequence text) {
        contentDescription = text;
    }

    public void setTooltipText(CharSequence text) {
        tooltip = text;
    }
}
