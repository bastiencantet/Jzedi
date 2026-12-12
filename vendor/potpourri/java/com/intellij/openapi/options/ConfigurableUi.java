package com.intellij.openapi.options;

import javax.swing.JComponent;

public interface ConfigurableUi<S> {
    void reset(S settings);
    boolean isModified(S settings);
    void apply(S settings) throws ConfigurationException;
    JComponent getComponent();
    default JComponent getPreferredFocusedComponent() { return null; }
    default Runnable enableSearch(String option) { return null; }
}
