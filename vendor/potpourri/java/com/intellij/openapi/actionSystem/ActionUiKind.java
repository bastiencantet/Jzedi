package com.intellij.openapi.actionSystem;

public interface ActionUiKind {
    final class Companion {
        private Companion() {}
    }

    Companion Companion = new Companion();
    ActionUiKind NONE = new ActionUiKind() {};
    Toolbar TOOLBAR = new Toolbar() {};
    Popup POPUP = new Popup() {};
    Popup MAIN_MENU = new Popup() {
        @Override public boolean isMainMenu() { return true; }
    };
    Popup SEARCH_POPUP = new Popup() {
        @Override public boolean isSearchPopup() { return true; }
    };

    interface Toolbar extends ActionUiKind {
        default boolean isHorizontal() { return true; }
    }

    interface Popup extends ActionUiKind {
        default boolean isMainMenu() { return false; }
        default boolean isSearchPopup() { return false; }
    }
}
