package com.intellij.util;

public enum ThreeState {
    YES, NO, UNSURE;

    public static ThreeState fromBoolean(boolean value) { return value ? YES : NO; }
}
