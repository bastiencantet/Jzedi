package com.intellij.ui.components;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.Action;
import javax.swing.JButton;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class ActionLink extends JButton {
    public ActionLink() { this(""); }
    public ActionLink(String text) { this(text, (ActionListener) null); }

    public ActionLink(Action action) {
        super(action);
        configure();
    }

    public ActionLink(String text, Function1<? super ActionEvent, Unit> listener) {
        this(text, (ActionListener) event -> listener.invoke(event));
    }

    public ActionLink(String text, ActionListener listener) {
        super(text);
        configure();
        if (listener != null) addActionListener(listener);
    }

    public ActionLink(String text, ActionListener listener, int mask, DefaultConstructorMarker marker) {
        this(text, (mask & 2) != 0 ? null : listener);
    }

    private void configure() {
        setBorderPainted(false);
        setContentAreaFilled(false);
        setHorizontalAlignment(LEADING);
    }
}
