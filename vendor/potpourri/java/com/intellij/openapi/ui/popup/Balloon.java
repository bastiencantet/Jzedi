package com.intellij.openapi.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.ui.awt.RelativePoint;
import java.awt.Dimension;
import java.awt.Rectangle;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;

public interface Balloon extends Disposable, LightweightWindow {
    enum Position { below, above, atLeft, atRight }
    enum Layer { normal, top }

    void show(RelativePoint point, Position position);
    void show(JLayeredPane pane);
    void showInCenterOf(JComponent component);
    Dimension getPreferredSize();
    void setBounds(Rectangle bounds);
    void addListener(JBPopupListener listener);
    void hide();
    void hide(boolean ok);
    default void hideImmediately() { hide(); }
    boolean isDisposed();
    void setTitle(String title);
    void revalidate();
}
