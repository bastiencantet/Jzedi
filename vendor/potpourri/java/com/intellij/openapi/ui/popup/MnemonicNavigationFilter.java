package com.intellij.openapi.ui.popup;

import java.util.List;

public interface MnemonicNavigationFilter<T> {
    int getMnemonicPos(T value);
    String getTextFor(T value);
    List<T> getValues();
    default String getMnemonicString(T value) {
        var text = getTextFor(value);
        int offset = getMnemonicPos(value);
        return offset < 0 || offset >= text.length() ? null : text.substring(offset, offset + 1);
    }
}
