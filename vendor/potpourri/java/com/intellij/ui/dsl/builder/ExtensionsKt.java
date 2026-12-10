package com.intellij.ui.dsl.builder;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.impl.ActionButton;

public final class ExtensionsKt {
    private ExtensionsKt() {}

    public static Cell<ActionButton> actionButton(Row row, AnAction action, String place) {
        return row.cell(new ActionButton(action, action.getTemplatePresentation(), place, null));
    }

    public static Cell<ActionButton> actionButton$default(Row row, AnAction action, String place,
                                                           int mask, Object marker) {
        return actionButton(row, action, (mask & 2) != 0 ? "unknown" : place);
    }
}
