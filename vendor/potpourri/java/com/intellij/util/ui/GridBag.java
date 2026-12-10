package com.intellij.util.ui;

import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.util.HashMap;
import java.util.Map;

public final class GridBag extends GridBagConstraints {
    private int defaultAnchor = CENTER;
    private int defaultFill = NONE;
    private final Map<Integer, Integer> columnAnchors = new HashMap<>();
    private final Map<Integer, Double> columnWeights = new HashMap<>();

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
        anchor = columnAnchors.getOrDefault(gridx, defaultAnchor);
        fill = defaultFill;
        weightx = columnWeights.getOrDefault(gridx, 0.0);
        weighty = 0;
        ipadx = ipady = 0;
        insets = new Insets(0, 0, 0, 0);
        return this;
    }

    public GridBag coverLine() { gridwidth = REMAINDER; return this; }
    public GridBag fillCellHorizontally() { fill = HORIZONTAL; return this; }
    public GridBag weightx(double value) { weightx = value; return this; }
    public GridBag insets(Insets value) { insets = (Insets) value.clone(); return this; }
    public GridBag setDefaultAnchor(int value) { defaultAnchor = value; return this; }
    public GridBag setDefaultAnchor(int column, int value) {
        if (value == -1) columnAnchors.remove(column);
        else columnAnchors.put(column, value);
        return this;
    }
    public GridBag setDefaultWeightX(int column, double value) {
        if (value == -1) columnWeights.remove(column);
        else columnWeights.put(column, value);
        return this;
    }
    public GridBag setDefaultFill(int value) { defaultFill = value; return this; }
}
