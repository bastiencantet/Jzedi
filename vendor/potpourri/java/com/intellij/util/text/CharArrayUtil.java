package com.intellij.util.text;

import java.io.Reader;

public final class CharArrayUtil {
    private CharArrayUtil() {}

    public static Reader readerFromCharSequence(CharSequence source) {
        return new CharSequenceReader(source);
    }
}
