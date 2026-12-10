package com.intellij.ui.components;

import com.intellij.util.ui.ComponentWithEmptyText;
import com.intellij.util.ui.StatusText;
import java.awt.Graphics;
import java.awt.LayoutManager;

public class JBPanelWithEmptyText extends JBPanel<JBPanelWithEmptyText> implements ComponentWithEmptyText {
    private final StatusText emptyText = new StatusText(this);

    public JBPanelWithEmptyText() {}
    public JBPanelWithEmptyText(LayoutManager layout) { super(layout); }

    public StatusText getEmptyText() { return emptyText; }

    public JBPanelWithEmptyText withEmptyText(String text) {
        emptyText.setText(text);
        return this;
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (getComponentCount() != 0 || emptyText.getText().isEmpty()) return;
        var metrics = graphics.getFontMetrics();
        graphics.setColor(getForeground());
        graphics.drawString(emptyText.getText(), (getWidth() - metrics.stringWidth(emptyText.getText())) / 2,
                (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2);
    }
}
