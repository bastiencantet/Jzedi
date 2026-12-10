package com.intellij.openapi.editor;

public final class EditorBundle {
    private EditorBundle() {}

    public static String message(String key, Object... arguments) {
        if ("notification.hide.message".equals(key)) return "Hide";
        return key;
    }
}
