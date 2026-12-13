package com.intellij.util.ui;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Builds a Swing form from label and control rows. */
public class FormBuilder {
    private final JPanel panel = new JPanel(new GridBagLayout());
    private boolean alignLabelOnRight;
    private int horizontalGap = 10;
    private int verticalGap = 4;
    private int row;

    public static FormBuilder createFormBuilder() { return new FormBuilder(); }
    public JPanel getPanel() { return panel; }
    public FormBuilder setAlignLabelOnRight(boolean value) { alignLabelOnRight = value; return this; }
    public FormBuilder setHorizontalGap(int value) { horizontalGap = value; return this; }
    public FormBuilder setVerticalGap(int value) { verticalGap = value; return this; }

    public FormBuilder addLabeledComponent(String text, JComponent component) {
        var label = new JLabel(text);
        label.setLabelFor(component);
        var constraints = constraints(0, verticalGap);
        constraints.anchor = alignLabelOnRight ? GridBagConstraints.EAST : GridBagConstraints.WEST;
        constraints.insets.right = horizontalGap;
        panel.add(label, constraints);
        var field = constraints(1, verticalGap);
        field.weightx = 1;
        panel.add(component, field);
        row++;
        return this;
    }

    public FormBuilder addComponent(JComponent component) {
        return addFullRow(component, verticalGap, false);
    }

    public FormBuilder addComponentFillVertically(JComponent component, int topInset) {
        return addFullRow(component, topInset, true);
    }

    private FormBuilder addFullRow(JComponent component, int topInset, boolean fillVertically) {
        var constraints = constraints(0, topInset);
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        if (fillVertically) {
            constraints.fill = GridBagConstraints.BOTH;
            constraints.weighty = 1;
        }
        panel.add(component, constraints);
        row++;
        return this;
    }

    private GridBagConstraints constraints(int column, int topInset) {
        var constraints = new GridBagConstraints();
        constraints.gridx = column;
        constraints.gridy = row;
        constraints.fill = column == 0 ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(row == 0 ? 0 : topInset, 0, 0, 0);
        return constraints;
    }
}
