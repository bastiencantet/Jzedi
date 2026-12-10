package com.intellij.ui.components;

import com.intellij.util.ui.StatusText;
import java.awt.Color;
import java.awt.Graphics;
import javax.swing.JTextField;
import javax.swing.UIManager;

public class JBTextField extends JTextField {
    private final StatusText emptyText = new StatusText(this);

    public JBTextField() {}
    public JBTextField(int columns) { super(columns); }
    public JBTextField(String text, int columns) { super(text, columns); }

    public StatusText getEmptyText() { return emptyText; }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (!getText().isEmpty() || hasFocus() || emptyText.getText().isEmpty()) return;
        var painter = graphics.create();
        try {
            Color hint = UIManager.getColor("TextField.inactiveForeground");
            painter.setColor(hint == null ? Color.GRAY : hint);
            var insets = getInsets();
            var metrics = painter.getFontMetrics(getFont());
            int bodyHeight = getHeight() - insets.top - insets.bottom;
            int baseline = insets.top + (bodyHeight - metrics.getHeight()) / 2 + metrics.getAscent();
            painter.clipRect(insets.left, insets.top, getWidth() - insets.left - insets.right, bodyHeight);
            painter.drawString(emptyText.getText(), insets.left, baseline);
        } finally {
            painter.dispose();
        }
    }
}
