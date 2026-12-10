package com.intellij.openapi.actionSystem;

import com.intellij.openapi.util.Key;

public interface Toggleable {
    Key<Boolean> SELECTED_PROPERTY = Key.create("selected");

    static boolean isSelected(Presentation presentation) {
        return Boolean.TRUE.equals(presentation.getClientProperty(SELECTED_PROPERTY));
    }

    static void setSelected(Presentation presentation, boolean selected) {
        presentation.putClientProperty(SELECTED_PROPERTY, selected);
    }
}
