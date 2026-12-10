package com.intellij.openapi.ui;

import javax.swing.JTextField;

public interface TextComponentAccessor<T> {
    TextComponentAccessor<JTextField> TEXT_FIELD_WHOLE_TEXT = new TextComponentAccessor<>() {
        @Override public String getText(JTextField field) { return field.getText(); }
        @Override public void setText(JTextField field, String value) { field.setText(value); }
    };

    String getText(T component);
    void setText(T component, String value);
}
