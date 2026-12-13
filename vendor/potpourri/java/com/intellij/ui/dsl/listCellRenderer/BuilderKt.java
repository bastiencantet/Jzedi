package com.intellij.ui.dsl.listCellRenderer;

import com.intellij.util.ui.UIUtil;
import java.awt.Color;
import java.awt.FlowLayout;
import java.util.Objects;
import javax.swing.*;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class BuilderKt {
    private BuilderKt() {}

    public static <T> ListCellRenderer<T> textListCellRenderer(Function1<? super T, String> text) {
        return textListCellRenderer("", text);
    }

    public static <T> ListCellRenderer<T> textListCellRenderer(String nullValue, Function1<? super T, String> text) {
        Objects.requireNonNull(text);
        return (list, value, index, selected, focused) -> {
            String label = value == null ? nullValue : text.invoke(value);
            var view = new DefaultListCellRenderer();
            view.putClientProperty("html.disable", Boolean.TRUE);
            return view.getListCellRendererComponent(list, label, index, selected, focused);
        };
    }

    public static <T> ListCellRenderer<T> listCellRenderer(Function1<? super LcrRow<T>, Unit> render) {
        Objects.requireNonNull(render);
        return (list, value, index, selected, focused) -> {
            var row = new Row<T>(list, value, index, selected, focused);
            render.invoke(row);
            return row.view;
        };
    }

    public static <T> ListCellRenderer<T> listCellRenderer(String nullValue,
                                                              Function1<? super LcrRow<T>, Unit> render) {
        Objects.requireNonNull(nullValue);
        Objects.requireNonNull(render);
        return BuilderKt.<T>listCellRenderer(row -> {
            if (row.getValue() == null) row.text(nullValue, null);
            else render.invoke(row);
            return Unit.INSTANCE;
        });
    }

    private record Row<T>(JList<? extends T> getList, T getValue, int getIndex,
                          boolean getSelected, boolean getCellHasFocus, JPanel view) implements LcrRow<T> {
        Row(JList<? extends T> list, T item, int index, boolean selected, boolean focus) {
            this(list, item, index, selected, focus, new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0)));
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            view.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        }
        @Override public Color getBackground() { return view.getBackground(); }
        @Override public void setBackground(Color color) { view.setBackground(color); }
        @Override public String getToolTipText() { return view.getToolTipText(); }
        @Override public void setToolTipText(String text) { view.setToolTipText(text); }

        private JLabel label(String text) {
            var label = new JLabel();
            label.putClientProperty("html.disable", Boolean.TRUE);
            label.setText(text);
            label.setForeground(getSelected ? getList.getSelectionForeground() : getList.getForeground());
            label.setFont(getList.getFont());
            label.setEnabled(getList.isEnabled());
            return label;
        }

        private void add(JLabel label, LcrInitParams params) {
            label.setHorizontalAlignment(switch (params.getAlign()) {
                case LEFT -> SwingConstants.LEADING;
                case CENTER -> SwingConstants.CENTER;
                case RIGHT -> SwingConstants.TRAILING;
            });
            if (params.getAccessibleName() != null) label.getAccessibleContext().setAccessibleName(params.getAccessibleName());
            view.add(label);
        }

        @Override public void icon(Icon icon, Function1<? super LcrIconInitParams, Unit> init) {
            var params = new LcrIconInitParams();
            if (init != null) init.invoke(params);
            var label = label(null);
            label.setIcon(icon);
            add(label, params);
        }

        @Override public void text(String text, Function1<? super LcrTextInitParams, Unit> init) {
            var params = new LcrTextInitParams(UIUtil.getLabelDisabledForeground());
            if (init != null) init.invoke(params);
            var label = label(text);
            if (params.getFont() != null) label.setFont(params.getFont());
            var style = params.getAttributes();
            if (style != null) {
                label.setFont(label.getFont().deriveFont(style.getFontStyle()));
                if (!getSelected && style.getFgColor() != null) label.setForeground(style.getFgColor());
            }
            if (!getSelected && params.getForeground() != null) label.setForeground(params.getForeground());
            add(label, params);
        }
    }
}
