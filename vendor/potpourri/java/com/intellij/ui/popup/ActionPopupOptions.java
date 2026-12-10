package com.intellij.ui.popup;

public final class ActionPopupOptions {
    public static final Companion Companion = new Companion();
    private static final ActionPopupOptions EMPTY = new ActionPopupOptions();

    private ActionPopupOptions() {}

    public static final class Companion {
        public ActionPopupOptions empty() { return EMPTY; }
    }
}
