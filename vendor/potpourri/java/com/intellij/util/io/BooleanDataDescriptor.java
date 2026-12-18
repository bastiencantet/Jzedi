package com.intellij.util.io;

public final class BooleanDataDescriptor extends InlineKeyDescriptor<Boolean> {
    public static final BooleanDataDescriptor INSTANCE = new BooleanDataDescriptor();
    @Override public int toInt(Boolean value) { return Boolean.TRUE.equals(value) ? 1 : 0; }
    @Override public Boolean fromInt(int value) { return value != 0; }
    @Override protected boolean isCompactFormat() { return true; }
}
