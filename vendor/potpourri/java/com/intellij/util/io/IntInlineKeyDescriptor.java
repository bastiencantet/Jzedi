package com.intellij.util.io;

public class IntInlineKeyDescriptor extends InlineKeyDescriptor<Integer> {
    @Override public int toInt(Integer value) { return value; }
    @Override public Integer fromInt(int value) { return value; }
}
