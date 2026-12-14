package com.intellij.openapi.ui;

import com.intellij.ui.PanelWithAnchor;
import com.intellij.ui.components.JBLabel;
import java.awt.BorderLayout;
import java.awt.Insets;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;

public class LabeledComponent<Comp extends JComponent> extends JPanel implements PanelWithAnchor {
    private final JBLabel label = new JBLabel();
    private Comp component;
    private String labelLocation = BorderLayout.NORTH;

    public LabeledComponent() {
        super(new BorderLayout(10, 2));
        add(label, labelLocation);
        setAnchor(label);
    }

    public static <Comp extends JComponent> LabeledComponent<Comp> create(Comp component, String text) {
        return create(component, text, BorderLayout.NORTH);
    }

    public static <Comp extends JComponent> LabeledComponent<Comp> create(Comp component, String text, String location) {
        var result = new LabeledComponent<Comp>();
        result.setComponent(Objects.requireNonNull(component));
        result.setText(Objects.requireNonNull(text));
        result.setLabelLocation(location);
        return result;
    }

    public void setText(String text) {
        String value = text == null ? "" : text;
        if (!value.isEmpty() && !value.endsWith(":") && !value.endsWith("：")) value += ":";
        int mnemonic = mnemonicIndex(value, '&');
        if (mnemonic < 0) mnemonic = mnemonicIndex(value, '\u001b');
        if (mnemonic >= 0) value = value.substring(0, mnemonic) + value.substring(mnemonic + 1);
        label.setText(value);
        label.setDisplayedMnemonic(mnemonic < 0 ? 0 : value.charAt(mnemonic));
        label.setDisplayedMnemonicIndex(mnemonic);
    }

    private static int mnemonicIndex(String text, char marker) {
        int position = text.indexOf(marker);
        return position >= 0 && position + 1 < text.length() && position == text.lastIndexOf(marker)
                ? position : -1;
    }

    public String getText() {
        String text = label.getText();
        int mnemonic = label.getDisplayedMnemonicIndex();
        if (mnemonic >= 0) text = text.substring(0, mnemonic) + '\u001b' + text.substring(mnemonic);
        return text.endsWith(":") ? text.substring(0, text.length() - 1) : text;
    }

    public String getRawText() { return label.getText().replace("\u001b", ""); }
    public JBLabel getLabel() { return label; }

    public void setComponent(Comp next) {
        if (component == next) return;
        if (component != null) remove(component);
        component = next;
        if (next != null) {
            if (!isEnabled()) next.setEnabled(false);
            add(next, BorderLayout.CENTER);
        }
        label.setLabelFor(next);
        revalidate();
        repaint();
    }

    public Comp getComponent() { return component; }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (component != null) component.setEnabled(enabled);
        label.setEnabled(enabled);
    }

    public void setLabelLocation(String location) {
        if (Objects.equals(labelLocation, location)) return;
        if (!BorderLayout.NORTH.equals(location) && !BorderLayout.SOUTH.equals(location)
                && !BorderLayout.WEST.equals(location) && !BorderLayout.EAST.equals(location)) return;
        remove(label);
        labelLocation = location;
        add(label, location);
        setAnchor(label);
        revalidate();
        repaint();
    }

    public String getLabelLocation() { return labelLocation; }
    public Insets getLabelInsets() { return label.getInsets(); }
    public void setLabelInsets(Insets insets) { label.setBorder(insets == null ? null : BorderFactory.createEmptyBorder(
            insets.top, insets.left, insets.bottom, insets.right)); }

    @Override public JComponent getOwnAnchor() { return label; }
    @Override public JComponent getAnchor() { return label.getAnchor(); }
    @Override public void setAnchor(JComponent anchor) { label.setAnchor(anchor); }
}
