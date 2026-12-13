package com.intellij.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.font.TextAttribute;
import java.util.ArrayList;
import java.util.Map;
import javax.swing.*;

public class SimpleColoredComponent extends JPanel implements ColoredTextContainer {
    private record Fragment(JLabel label, boolean main, Object tag) {}

    private final ArrayList<Fragment> fragments = new ArrayList<>();
    private final JLabel icon = new JLabel();
    private Insets padding = new Insets(1, 2, 1, 2);
    private boolean paintFocusBorder = true;

    public SimpleColoredComponent() {
        setLayout(new BoxLayout(this, BoxLayout.LINE_AXIS));
        setOpaque(false);
        add(icon);
    }

    public Insets getIpad() { return padding; }
    public void setIpad(Insets value) {
        padding = (Insets) java.util.Objects.requireNonNull(value).clone();
        revalidate();
    }

    public void setPaintFocusBorder(boolean value) {
        paintFocusBorder = value;
        repaint();
    }

    @Override protected void paintBorder(Graphics graphics) {
        super.paintBorder(graphics);
        if (paintFocusBorder && hasFocus()) {
            Color color = UIManager.getColor("Tree.selectionBorderColor");
            if (color == null) color = getForeground();
            Graphics focus = graphics.create();
            try {
                focus.setColor(color);
                focus.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            } finally {
                focus.dispose();
            }
        }
    }
    public void setIcon(Icon icon) { this.icon.setIcon(icon); }
    public Icon getIcon() { return icon.getIcon(); }

    public SimpleColoredComponent append(String fragment) {
        append(fragment, SimpleTextAttributes.REGULAR_ATTRIBUTES);
        return this;
    }

    public void append(String fragment, SimpleTextAttributes attributes) {
        append(fragment, attributes, true);
    }

    public void append(String fragment, SimpleTextAttributes attributes, boolean mainText) {
        addFragment(fragment, attributes, mainText, null);
    }

    public void append(String fragment, SimpleTextAttributes attributes, Object tag) {
        addFragment(fragment, attributes, true, tag);
    }

    private void addFragment(String text, SimpleTextAttributes attributes, boolean mainText, Object tag) {
        var label = new JLabel();
        label.putClientProperty("html.disable", true);
        label.setText(text);
        Font font = getFont() == null ? label.getFont() : getFont();
        float size = font.getSize2D();
        if (attributes.isSmaller()) size = Math.max(1, size - 2);
        font = font.deriveFont(attributes.getFontStyle(), size);
        if ((attributes.getStyle() & SimpleTextAttributes.STYLE_UNDERLINE) != 0)
            font = font.deriveFont(Map.of(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON));
        label.setFont(font);
        label.setForeground(attributes.getFgColor() == null ? getForeground() : attributes.getFgColor());
        if (attributes.getBgColor() != null) {
            label.setOpaque(true);
            label.setBackground(attributes.getBgColor());
        }
        fragments.add(new Fragment(label, mainText, tag));
        add(label);
    }

    @Override public Insets getInsets() {
        return getInsets(new Insets(0, 0, 0, 0));
    }

    @Override public Insets getInsets(Insets insets) {
        super.getInsets(insets);
        if (padding != null)
            insets.set(insets.top + padding.top, insets.left + padding.left,
                       insets.bottom + padding.bottom, insets.right + padding.right);
        return insets;
    }

    public CharSequence getCharSequence(boolean mainTextOnly) {
        var result = new StringBuilder();
        for (var fragment : fragments) {
            if (!mainTextOnly || fragment.main()) result.append(fragment.label().getText());
        }
        return result;
    }

    public record ActionFragment(String label, Runnable action) {}

    /** Actions drawn as renderer fragments have no separate Swing button. */
    public java.util.List<ActionFragment> getActionFragments() {
        var actions = new ArrayList<ActionFragment>();
        for (var fragment : fragments) {
            String label = fragment.label().getText();
            if (fragment.tag() instanceof Runnable action && label != null && !label.isBlank()
                    && fragment.label().isVisible())
                actions.add(new ActionFragment(label, action));
        }
        return actions;
    }

    public ActionFragment getSingleActionFragment() {
        if (fragments.size() != 1) return null;
        var fragment = fragments.get(0);
        String label = fragment.label().getText();
        if (fragment.tag() instanceof Runnable action && fragment.label().isVisible()
                && fragment.label().isEnabled() && label != null && !label.isBlank())
            return new ActionFragment(label, action);
        return null;
    }

    public Object getFragmentTagAt(int x) {
        for (var fragment : fragments) {
            var label = fragment.label();
            if (x >= label.getX() && x < label.getX() + label.getWidth()) return fragment.tag();
        }
        return null;
    }

    public void clear() {
        for (var fragment : fragments) remove(fragment.label());
        fragments.clear();
        setIcon(null);
        setToolTipText(null);
    }
}
