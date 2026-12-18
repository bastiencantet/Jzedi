package com.intellij.openapi.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.ui.awt.RelativePoint;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.Icon;
import javax.swing.JComponent;

public interface JBPopup extends Disposable, LightweightWindow {
    String KEY = "JBPopup";

    void show(RelativePoint anchor);
    default void show(Component component) { showUnderneathOf(component); }
    default void showInFocusCenter() { show((RelativePoint) null); }
    default void showCenteredInCurrentWindow(Project project) { showInFocusCenter(); }

    default void showUnderneathOf(Component component) {
        show(new RelativePoint(component, new Point(0, component.getHeight())));
    }
    default void showInCenterOf(Component component) {
        show(new RelativePoint(component, new Point(component.getWidth() / 2, component.getHeight() / 2)));
    }
    default void showInScreenCoordinates(Component owner, Point point) {
        var relative = new Point(point);
        javax.swing.SwingUtilities.convertPointFromScreen(relative, owner);
        show(new RelativePoint(owner, relative));
    }
    default Point getBestPositionFor(DataContext context) { return JBPopupFactory.getInstance().guessBestPopupLocation(context).getScreenPoint(); }
    default void showInBestPositionFor(DataContext context) { show(JBPopupFactory.getInstance().guessBestPopupLocation(context)); }
    default void showInBestPositionFor(Editor editor) { show(JBPopupFactory.getInstance().guessBestPopupLocation(editor)); }

    default void closeOk(InputEvent event) { dispose(); }
    default void cancel() { cancel(null); }
    default void cancel(InputEvent event) { dispose(); }
    default boolean canClose() { return !isDisposed(); }
    default boolean isDisposed() { return com.intellij.openapi.util.Disposer.isDisposed(this); }
    default boolean isVisible() { return getContent().isShowing(); }
    default boolean canShow() { return !isDisposed() && !isVisible(); }
    default boolean isFocused() { return getContent().isFocusOwner(); }
    default boolean isPersistent() { return false; }
    default boolean isModalContext() { return false; }
    default boolean isNativePopup() { return false; }
    default boolean isCancelKeyEnabled() { return true; }

    default JComponent getContent() { throw unsupported(); }
    default Component getOwner() { return null; }
    default Dimension getSize() { return getContent().getSize(); }
    default void setSize(Dimension size) { getContent().setSize(size); }
    default void setSize(Point location, Dimension size) { setLocation(location); setSize(size); }
    default void setBounds(Rectangle bounds) { setSize(bounds.getLocation(), bounds.getSize()); }
    default Point getLocationOnScreen() { return getContent().getLocationOnScreen(); }
    default void setLocation(Point location) { getContent().setLocation(location); }
    default void setMinimumSize(Dimension size) { getContent().setMinimumSize(size); }
    default void setUiVisible(boolean visible) { getContent().setVisible(visible); }
    default void setCaption(String caption) { throw unsupported(); }
    default void setCaptionIcon(Icon icon) { throw unsupported(); }
    default void setCaptionIconPosition(boolean before) { throw unsupported(); }
    default void setAdText(String text, int alignment) { throw unsupported(); }
    default void setRequestFocus(boolean focus) { throw unsupported(); }
    default void moveToFitScreen() { throw unsupported(); }
    default void pack(boolean width, boolean height) {
        var current = getSize();
        var preferred = getContent().getPreferredSize();
        setSize(new Dimension(width ? preferred.width : current.width, height ? preferred.height : current.height));
    }
    default void setFinalRunnable(Runnable operation) { throw unsupported(); }
    default void setUserData(java.util.List<Object> values) { throw unsupported(); }
    default <T> T getUserData(Class<T> type) { return null; }
    default void addListener(JBPopupListener listener) { throw unsupported(); }
    default void removeListener(JBPopupListener listener) { throw unsupported(); }
    default boolean dispatchKeyEvent(KeyEvent event) { return false; }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("This popup does not expose a Swing surface");
    }
}
