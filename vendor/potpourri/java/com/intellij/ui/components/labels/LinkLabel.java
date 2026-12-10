package com.intellij.ui.components.labels;

import java.awt.event.*;
import javax.swing.*;

public class LinkLabel<T> extends JLabel {
    private LinkListener<T> listener;
    private T data;

    public LinkLabel() { this("", null, null, null); }
    public LinkLabel(String text, Icon icon) { this(text, icon, null, null); }
    public LinkLabel(String text, Icon icon, LinkListener<T> listener) { this(text, icon, listener, null); }
    public LinkLabel(String text, Icon icon, LinkListener<T> listener, T data) {
        super(text, icon, LEADING);
        setListener(listener, data);
        setFocusable(true);
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1) doClick();
            }
        });
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "activate");
        getActionMap().put("activate", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { doClick(); }
        });
    }
    public void setListener(LinkListener<T> listener, T data) {
        this.listener = listener;
        this.data = data;
    }
    public void doClick() {
        if (isEnabled() && listener != null) listener.linkSelected(this, data);
    }
}
