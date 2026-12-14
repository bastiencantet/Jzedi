package com.intellij.ui;

import javax.swing.JComponent;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

public class JBIntSpinner extends JSpinner {
    public JBIntSpinner(int initial, int min, int max) {
        this(initial, min, max, 1);
    }

    public JBIntSpinner(int initial, int min, int max, int step) {
        super(new SpinnerNumberModel(initial, min, max, step));
        var editor = new NumberEditor(this, "#");
        var field = editor.getTextField();
        field.setColumns(Math.max(4, field.getColumns()));
        setEditor(editor);
    }

    @Override public void setEditor(JComponent editor) {
        if (!(editor instanceof NumberEditor))
            throw new IllegalArgumentException("JBIntSpinner requires a NumberEditor");
        super.setEditor(editor);
    }

    private SpinnerNumberModel numberModel() {
        return (SpinnerNumberModel) getModel();
    }

    public void setMin(int min) { numberModel().setMinimum(min); }
    public void setMax(int max) { numberModel().setMaximum(max); }
    public int getMin() { return ((Number) numberModel().getMinimum()).intValue(); }
    public int getMax() { return ((Number) numberModel().getMaximum()).intValue(); }
    public void setNumber(int value) { setValue(Math.max(getMin(), Math.min(getMax(), value))); }
    public int getNumber() { return numberModel().getNumber().intValue(); }
}
