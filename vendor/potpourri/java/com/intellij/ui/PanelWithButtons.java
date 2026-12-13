package com.intellij.ui;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;

public abstract class PanelWithButtons extends JPanel {
    public PanelWithButtons() { super(new GridBagLayout()); }

    protected void initPanel() {
        var main = createMainComponent();
        var buttons = createButtons();
        String label = getLabelText();
        if (label != null) setBorder(IdeBorderFactory.createTitledBorder(label, false));
        add(main, new GridBagConstraints(0, 0, 1, GridBagConstraints.REMAINDER, 1, 1,
                GridBagConstraints.NORTHWEST, GridBagConstraints.BOTH, new Insets(0, 0, 0, 0), 0, 0));
        for (int i = 0; i < buttons.length; i++) {
            add(buttons[i], new GridBagConstraints(1, i, 1, 1, 0, i == buttons.length - 1 ? 1 : 0,
                    GridBagConstraints.NORTH, GridBagConstraints.HORIZONTAL, new Insets(0, 4, 4, 0), 0, 0));
        }
    }

    protected abstract String getLabelText();
    protected abstract JButton[] createButtons();
    protected abstract JComponent createMainComponent();
}
