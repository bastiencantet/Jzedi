package com.intellij.openapi.ui.popup;

import com.intellij.openapi.editor.Editor;

public interface ListPopup extends JBPopup {
    default void showInBestPositionFor(Editor editor) { showInFocusCenter(); }
}
