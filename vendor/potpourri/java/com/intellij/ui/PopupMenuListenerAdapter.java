package com.intellij.ui;

import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

public class PopupMenuListenerAdapter implements PopupMenuListener {
    @Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {}
    @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {}
    @Override public void popupMenuCanceled(PopupMenuEvent event) {}
}
