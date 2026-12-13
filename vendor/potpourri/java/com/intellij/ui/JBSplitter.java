package com.intellij.ui;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.ui.Splitter;

public class JBSplitter extends Splitter {
    private final float defaultProportion;
    private String proportionKey;
    private PropertiesComponent properties;
    public JBSplitter() { this(false); }
    public JBSplitter(boolean vertical) { this(vertical, 0.5f); }
    public JBSplitter(float proportion) { this(false, proportion); }
    public JBSplitter(boolean vertical, float proportion) {
        super(vertical, proportion);
        defaultProportion = proportion;
    }

    public final String getSplitterProportionKey() { return proportionKey; }

    public final void setSplitterProportionKey(String key) {
        proportionKey = key;
        // A later Swing layout or drag may run without the original plugin context.
        properties = key == null || key.isEmpty() ? null : PropertiesComponent.getInstance();
    }

    @Override public void addNotify() {
        super.addNotify();
        loadProportion();
    }

    @Override public void setProportion(float value) {
        super.setProportion(value);
        saveProportion();
    }

    @Override protected void dividerMoved() {
        saveProportion();
    }

    protected void loadProportion() {
        if (properties == null) return;
        String stored = properties.getValue(proportionKey);
        if (stored == null) return;
        float value;
        try {
            value = Float.parseFloat(stored);
        } catch (NumberFormatException invalid) {
            return;
        }
        if (Float.isFinite(value) && value >= 0 && value <= 1) super.setProportion(value);
    }

    protected void saveProportion() {
        if (properties == null) return;
        float value = getProportion();
        properties.setValue(proportionKey, Float.compare(value, defaultProportion) == 0 ? null : Float.toString(value));
    }
}
