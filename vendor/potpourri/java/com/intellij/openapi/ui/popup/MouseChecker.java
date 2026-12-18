package com.intellij.openapi.ui.popup;

import java.awt.event.MouseEvent;

@FunctionalInterface
public interface MouseChecker {
    boolean check(MouseEvent event);
}
