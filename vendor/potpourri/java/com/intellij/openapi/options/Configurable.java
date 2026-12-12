package com.intellij.openapi.options;

import javax.swing.*;

public interface Configurable extends UnnamedConfigurable {
    String getDisplayName();
    default String getDisplayNameFast() { return getDisplayName(); }
    default String getHelpTopic() { return null; }
    default void focusOn(String option) {}
    static boolean isFieldModified(JTextField field, String value) {
        return !field.getText().trim().equals(value);
    }
    static boolean isFieldModified(JTextField field, int value) {
        try { return Integer.parseInt(field.getText().trim()) != value; }
        catch (NumberFormatException invalid) { return false; }
    }
    static boolean isCheckboxModified(JCheckBox field, boolean value) {
        return field.isSelected() != value;
    }
    default boolean isModified(JTextField field, String value) { return isFieldModified(field, value); }
    default boolean isModified(JToggleButton field, boolean value) { return field.isSelected() != value; }

    interface WithEpDependencies {
        java.util.Collection<com.intellij.openapi.extensions.BaseExtensionPointName<?>> getDependencies();
    }
    interface VariableProjectAppLevel { boolean isProjectLevel(); }
    interface NoScroll {}
    interface NoMargin {}
    interface Composite { Configurable[] getConfigurables(); }
}
