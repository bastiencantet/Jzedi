package com.intellij.ui;

import com.intellij.ui.components.JBLabel;
import java.awt.Component;
import java.awt.Dimension;
import java.util.Objects;
import com.intellij.util.Function;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.ListCellRenderer;

public abstract class SimpleListCellRenderer<T> extends JBLabel implements ListCellRenderer<T> {
    private final DefaultListCellRenderer defaults = new DefaultListCellRenderer();

    @FunctionalInterface
    public interface Customizer<T> {
        void customize(JBLabel label, T value, int index);
    }

    public static <T> SimpleListCellRenderer<T> create(String nullText, Function<? super T, String> text) {
        Objects.requireNonNull(text);
        return create((label, value, index) -> label.setText(value == null ? nullText : text.apply(value)));
    }

    public static <T> SimpleListCellRenderer<T> create(Customizer<? super T> customizer) {
        Objects.requireNonNull(customizer);
        return new SimpleListCellRenderer<>() {
            @Override public void customize(JList<? extends T> list, T value, int index, boolean selected, boolean focus) {
                customizer.customize(this, value, index);
            }
        };
    }

    @Override public Component getListCellRendererComponent(JList<? extends T> list, T value, int index,
                                                            boolean selected, boolean focus) {
        defaults.getListCellRendererComponent(list, "", index, selected, focus);
        setFont(list.getFont());
        setComponentOrientation(list.getComponentOrientation());
        setEnabled(list.isEnabled());
        setOpaque(true);
        setBorder(defaults.getBorder());
        setForeground(defaults.getForeground());
        setBackground(defaults.getBackground());
        setText("");
        setIcon(null);
        setToolTipText(null);
        customize(list, value, index, selected, focus);
        return this;
    }

    public abstract void customize(JList<? extends T> list, T value, int index, boolean selected, boolean focus);

    @Override public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        if (getFont() != null && !isPreferredSizeSet()) {
            var insets = getInsets();
            size.height = Math.max(size.height, getFontMetrics(getFont()).getHeight() + insets.top + insets.bottom);
        }
        return size;
    }
}
