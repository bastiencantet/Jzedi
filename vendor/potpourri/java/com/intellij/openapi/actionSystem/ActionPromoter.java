package com.intellij.openapi.actionSystem;

import com.intellij.openapi.extensions.ExtensionPointName;
import java.util.List;

/** Allows shortcut handlers to prioritize or suppress actions for a given context. */
public interface ActionPromoter {
    // Resolve the extension point in the current window's class loader on each lookup.
    ExtensionPointName<ActionPromoter> EP_NAME = new ExtensionPointName<>("com.intellij.actionPromoter");

    /** Returns the candidates to try first, or null to leave their order alone. */
    default List<AnAction> promote(List<? extends AnAction> actions, DataContext context) {
        return null;
    }

    /** Returns the candidates to omit, or null to keep them all. */
    default List<AnAction> suppress(List<? extends AnAction> actions, DataContext context) {
        return null;
    }
}
