package com.intellij.openapi.options.advanced;

import com.intellij.openapi.application.ApplicationManager;

public final class AdvancedSettings {
    private static final String PREFIX = "@advancedSetting:";
    public static final Companion Companion = new Companion();

    public static final class Companion {
        public String getString(String id) {
            var app = (ApplicationManager) ApplicationManager.getApplication();
            String value = app.declaredValue(PREFIX + id);
            if (value == null) throw new IllegalArgumentException("Unknown advanced setting: " + id);
            return value;
        }
        public int getInt(String id) { return Integer.parseInt(getString(id)); }
        public boolean getBoolean(String id) {
            return switch (getString(id)) {
                case "true" -> true;
                case "false" -> false;
                default -> throw new IllegalArgumentException("Expected a boolean setting: " + id);
            };
        }
    }
    public static boolean getBoolean(String id) { return Companion.getBoolean(id); }
    public static int getInt(String id) { return Companion.getInt(id); }
    public static String getString(String id) { return Companion.getString(id); }
}
