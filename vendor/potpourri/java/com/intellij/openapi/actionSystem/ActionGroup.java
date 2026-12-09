package com.intellij.openapi.actionSystem;

import java.util.function.Supplier;
import javax.swing.Icon;

public abstract class ActionGroup extends AnAction {
    public static final ActionGroup EMPTY_GROUP = new ActionGroup() {
        @Override public AnAction[] getChildren(AnActionEvent event) { return EMPTY_ARRAY; }
    };

    public ActionGroup() {}
    public ActionGroup(String name, boolean popup) {
        super(name);
        setPopup(popup);
    }
    public ActionGroup(Supplier<String> name, boolean popup) {
        super(name);
        setPopup(popup);
    }
    public ActionGroup(String text, String description, Icon icon) { super(text, description, icon); }

    public final boolean isPopup() { return getTemplatePresentation().isPopupGroup(); }
    public final void setPopup(boolean popup) { getTemplatePresentation().setPopupGroup(popup); }
    public abstract AnAction[] getChildren(AnActionEvent event);
    @Override public void actionPerformed(AnActionEvent event) {
        throw new UnsupportedOperationException("Select a child of this action group");
    }
}
