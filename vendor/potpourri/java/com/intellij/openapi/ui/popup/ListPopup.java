package com.intellij.openapi.ui.popup;

import java.awt.event.InputEvent;
import javax.swing.event.ListSelectionListener;

public interface ListPopup extends JBPopup {
    default ListPopupStep<?> getListStep() { throw new UnsupportedOperationException("This popup does not expose a list step"); }
    default void handleSelect(boolean finalChoice) { handleSelect(finalChoice, null); }
    default void handleSelect(boolean finalChoice, InputEvent input) { if (finalChoice) closeOk(input); }
    default void setHandleAutoSelectionBeforeShow(boolean value) { throw new UnsupportedOperationException("Automatic selection is unavailable"); }
    default void addListSelectionListener(ListSelectionListener listener) { throw new UnsupportedOperationException("List selection is unavailable"); }
    default void setShowSubmenuOnHover(boolean value) { throw new UnsupportedOperationException("Submenus are unavailable"); }
    default boolean isShowSubmenuOnHover() { return false; }
    default void setExecuteExpandedItemOnClick(boolean value) { throw new UnsupportedOperationException("Submenus are unavailable"); }
}
