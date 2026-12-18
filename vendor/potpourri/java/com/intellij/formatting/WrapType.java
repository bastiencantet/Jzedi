package com.intellij.formatting;

public enum WrapType {
    ALWAYS(2), NORMAL(1), NONE(0), CHOP_DOWN_IF_LONG(5);
    private final int code;
    WrapType(int code) { this.code = code; }
    public int getLegacyRepresentation() { return code; }
    public static WrapType byLegacyRepresentation(int value) {
        for (var type : values()) if (type.code == value) return type;
        return value == 4 ? CHOP_DOWN_IF_LONG : NONE;
    }
}
