package com.intellij.util.ui;

import java.awt.GridBagConstraints;
import java.awt.Insets;

public final class GridBag extends GridBagConstraints {
    private int defaultAnchor = CENTER;

    public GridBag() { gridx = gridy = -1; }

    public GridBag nextLine() {
        gridx = -1;
        gridy++;
        return reset();
    }

    public GridBag next() {
        gridx++;
        return reset();
    }

    public GridBag reset() {
        gridwidth = gridheight = 1;
        anchor = defaultAnchor;
        fill = NONE;
        weightx = weighty = 0;
        ipadx = ipady = 0;
        insets = new Insets(0, 0, 0, 0);
        return this;
    }

    public GridBag coverLine() { gridwidth = REMAINDER; return this; }
    public GridBag fillCellHorizontally() { fill = HORIZONTAL; return this; }
    public GridBag weightx(double value) { weightx = value; return this; }
    public GridBag insets(Insets value) { insets = (Insets) value.clone(); return this; }
    public GridBag setDefaultAnchor(int value) { defaultAnchor = value; return this; }
}
