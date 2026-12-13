package com.intellij.openapi.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.ui.awt.RelativePoint;
import java.awt.Component;
import java.awt.Point;

public interface JBPopup extends Disposable {
    void show(RelativePoint anchor);

    default void showInFocusCenter() { show(null); }

    default void showUnderneathOf(Component component) {
        show(new RelativePoint(component, new Point(0, component.getHeight())));
    }

    default void showInCenterOf(Component component) {
        show(new RelativePoint(component, new Point(component.getWidth() / 2, component.getHeight() / 2)));
    }
}
