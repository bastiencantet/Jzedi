package com.intellij.openapi.options;

import javax.swing.JComponent;

public interface UnnamedConfigurable {
    JComponent createComponent();
    default JComponent getPreferredFocusedComponent() { return null; }
    boolean isModified();
    void apply() throws ConfigurationException;
    default void reset() {}
    default void cancel() {}
    default void disposeUIResources() {}
}
