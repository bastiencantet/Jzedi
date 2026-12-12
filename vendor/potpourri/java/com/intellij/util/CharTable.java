package com.intellij.util;

import com.intellij.openapi.util.Key;

public interface CharTable {
    Key<CharTable> CHAR_TABLE_KEY = Key.create("char.table");
    CharSequence intern(CharSequence text);
    CharSequence intern(CharSequence text, int start, int end);
}
