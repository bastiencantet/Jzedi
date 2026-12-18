package com.intellij.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.BalloonBuilder;
import com.intellij.openapi.ui.popup.JBPopupAdapter;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.awt.RelativePoint;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;

public final class SwingBalloonBuilder implements BalloonBuilder {
    public static final String BALLOON_PROPERTY = "IntelliJ.Balloon";

    private final JComponent content;
    private JEditorPane html;
    private Color border;
    private Color fill;
    private Insets borderInsets;
    private Insets contentInsets = new Insets(6, 8, 6, 8);
    private boolean outside = true;
    private boolean closeButton;
    private boolean closeClick = true;
    private boolean linkClick = true;
    private boolean dialog;
    private boolean shadow = true;
    private boolean focus;
    private long timeout;
    private String title;
    private ActionListener clickHandler;
    private boolean hideAfterClick;
    private Disposable parent;

    public SwingBalloonBuilder(JComponent content) { this.content = Objects.requireNonNull(content); }

    public static SwingBalloonBuilder forHtml(String text, Icon icon, Color fill, Color border,
                                              HyperlinkListener listener) {
        var editor = new JEditorPane("text/html", text);
        editor.setEditable(false);
        editor.setOpaque(false);
        if (listener != null) editor.addHyperlinkListener(listener);
        var panel = new JPanel(new BorderLayout(8, 0));
        panel.setOpaque(false);
        if (icon != null) panel.add(new JLabel(icon), BorderLayout.WEST);
        panel.add(editor, BorderLayout.CENTER);
        var builder = new SwingBalloonBuilder(panel);
        builder.html = editor;
        builder.setFillColor(fill).setBorderColor(border);
        return builder;
    }

    @Override public BalloonBuilder setBorderColor(Color value) { border = value; return this; }
    @Override public BalloonBuilder setBorderInsets(Insets value) { borderInsets = (Insets) value.clone(); return this; }
    @Override public BalloonBuilder setFillColor(Color value) { fill = value; return this; }
    @Override public BalloonBuilder setHideOnClickOutside(boolean value) { outside = value; return this; }
    @Override public BalloonBuilder setCloseButtonEnabled(boolean value) { closeButton = value; return this; }
    @Override public BalloonBuilder setFadeoutTime(long value) { timeout = value; return this; }
    @Override public BalloonBuilder setHideOnLinkClick(boolean value) { linkClick = value; return this; }
    @Override public BalloonBuilder setClickHandler(ActionListener value, boolean close) {
        clickHandler = value;
        hideAfterClick = close;
        return this;
    }
    @Override public BalloonBuilder setDialogMode(boolean value) { dialog = value; return this; }
    @Override public BalloonBuilder setTitle(String value) { title = value; return this; }
    @Override public BalloonBuilder setContentInsets(Insets value) { contentInsets = (Insets) value.clone(); return this; }
    @Override public BalloonBuilder setShadow(boolean value) { shadow = value; return this; }
    @Override public BalloonBuilder setRequestFocus(boolean value) { focus = value; return this; }
    @Override public BalloonBuilder setHideOnCloseClick(boolean value) { closeClick = value; return this; }
    @Override public BalloonBuilder setDisposable(Disposable value) { parent = value; return this; }

    @Override public Balloon createBalloon() {
        var panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createCompoundBorder(
                borderInsets == null ? null : BorderFactory.createEmptyBorder(
                        borderInsets.top, borderInsets.left, borderInsets.bottom, borderInsets.right),
                BorderFactory.createEmptyBorder(contentInsets.top, contentInsets.left, contentInsets.bottom, contentInsets.right)));
        if (fill != null) panel.setBackground(fill);
        panel.add(content, BorderLayout.CENTER);
        var popup = (SwingPopup) new SwingComponentPopupBuilder(panel, content)
                .setTitle(title).setCancelOnClickOutside(outside).setShowShadow(shadow)
                .setModalContext(dialog).setRequestFocus(focus).setFocusable(focus || dialog)
                .setBorderColor(border).createPopup();
        var balloon = new SwingBalloon(panel, popup);
        panel.putClientProperty(BALLOON_PROPERTY, balloon);
        if (closeButton) {
            var button = new JButton("×");
            button.getAccessibleContext().setAccessibleName("Close");
            boolean hide = closeClick;
            button.addActionListener(event -> { if (hide) balloon.hide(); });
            panel.add(button, BorderLayout.EAST);
        }
        if (clickHandler != null) {
            ActionListener handler = clickHandler;
            boolean close = hideAfterClick;
            var target = html == null ? content : html;
            var mouse = new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent event) {
                    if (event.getButton() != MouseEvent.BUTTON1) return;
                    handler.actionPerformed(new ActionEvent(target, ActionEvent.ACTION_PERFORMED,
                            "balloonClick", event.getWhen(), event.getModifiersEx()));
                    if (close) balloon.hide(true);
                }
            };
            target.addMouseListener(mouse);
            popup.onCleanup(() -> target.removeMouseListener(mouse));
        }
        if (html != null && linkClick) {
            JEditorPane target = html;
            HyperlinkListener listener = event -> {
                if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) balloon.hide(true);
            };
            target.addHyperlinkListener(listener);
            popup.onCleanup(() -> target.removeHyperlinkListener(listener));
        }
        if (timeout > 0) {
            var timer = new Timer((int)Math.min(timeout, Integer.MAX_VALUE), event -> balloon.hide());
            timer.setRepeats(false);
            popup.addListener(new JBPopupAdapter() {
                @Override public void beforeShown(LightweightWindowEvent event) { timer.start(); }
            });
            popup.onCleanup(timer::stop);
        }
        if (parent != null) {
            Disposable guard = balloon::dispose;
            if (Disposer.tryRegister(parent, guard)) popup.onCleanup(() -> Disposer.dispose(guard));
            else balloon.dispose();
        }
        return balloon;
    }

    private record SwingBalloon(JPanel panel, SwingPopup popup) implements Balloon {
        @Override public void show(RelativePoint anchor, Position position) {
            Point point = anchor.getPoint();
            Dimension size = getPreferredSize();
            switch (position) {
                case below -> point.translate(-size.width / 2, 0);
                case above -> point.translate(-size.width / 2, -size.height);
                case atLeft -> point.translate(-size.width, -size.height / 2);
                case atRight -> point.translate(0, -size.height / 2);
            }
            popup.show(anchor.getComponent() == null ? new RelativePoint(point) : new RelativePoint(anchor.getComponent(), point));
        }
        @Override public void show(JLayeredPane pane) { popup.showInCenterOf(pane); }
        @Override public void showInCenterOf(JComponent component) { popup.showInCenterOf(component); }
        @Override public Dimension getPreferredSize() { return popup.getContent().getPreferredSize(); }
        @Override public void setBounds(Rectangle bounds) { popup.setSize(bounds.getSize()); popup.setLocation(bounds.getLocation()); }
        @Override public void addListener(JBPopupListener listener) {
            popup.addListener(new JBPopupAdapter() {
                @Override public void beforeShown(LightweightWindowEvent event) {
                    listener.beforeShown(new LightweightWindowEvent(SwingBalloon.this, event.isOk()));
                }
                @Override public void onClosed(LightweightWindowEvent event) {
                    listener.onClosed(new LightweightWindowEvent(SwingBalloon.this, event.isOk()));
                }
            });
        }
        @Override public void hide() { popup.cancel(); }
        @Override public void hide(boolean ok) { if (ok) popup.closeOk(null); else hide(); }
        @Override public boolean isDisposed() { return popup.isDisposed(); }
        @Override public void setTitle(String value) { popup.setCaption(value); }
        @Override public void revalidate() { panel.revalidate(); if (popup.isVisible()) popup.pack(true, true); }
        @Override public void dispose() { popup.dispose(); }
    }
}
