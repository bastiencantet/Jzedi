package com.intellij.ui.components;

import com.intellij.ui.AnchorableComponent;
import java.awt.Dimension;
import javax.swing.Action;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JRadioButton;

public class JBRadioButton extends JRadioButton implements AnchorableComponent {
    private JComponent anchor;

    public JBRadioButton() {}
    public JBRadioButton(Icon icon) { super(icon); }
    public JBRadioButton(Action action) { super(action); }
    public JBRadioButton(Icon icon, boolean selected) { super(icon, selected); }
    public JBRadioButton(String text) { super(text); }
    public JBRadioButton(String text, boolean selected) { super(text, selected); }
    public JBRadioButton(String text, Icon icon) { super(text, icon); }
    public JBRadioButton(String text, Icon icon, boolean selected) { super(text, icon, selected); }

    public JComponent getAnchor() { return anchor; }
    public void setAnchor(JComponent component) { anchor = component; revalidate(); }

    @Override public Dimension getPreferredSize() {
        var size = super.getPreferredSize();
        if (anchor != null && anchor != this) size.width = Math.max(size.width, anchor.getPreferredSize().width);
        return size;
    }
}
