package com.intellij.openapi.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Editor;
import com.intellij.ui.awt.RelativePoint;
import java.awt.Component;
import java.awt.Point;

public interface ListPopup extends Disposable {
    void show(RelativePoint anchor);

    default void showInFocusCenter() { show(null); }
    default void showUnderneathOf(Component component) {
        show(new RelativePoint(component, new Point(0, component.getHeight())));
    }
    default void showInBestPositionFor(Editor editor) { showInFocusCenter(); }
}
