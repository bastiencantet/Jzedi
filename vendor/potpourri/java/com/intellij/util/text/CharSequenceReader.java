package com.intellij.util.text;

import java.io.Reader;
import java.util.Objects;

/** Reads a character sequence directly, without materializing another buffer. */
public final class CharSequenceReader extends Reader {
    private final CharSequence text;
    private int position;

    public CharSequenceReader(CharSequence text) {
        this.text = Objects.requireNonNull(text);
    }

    @Override public int read() {
        synchronized (lock) {
            if (position >= text.length()) return -1;
            return text.charAt(position++);
        }
    }

    @Override public int read(char[] buffer, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) return 0;
        synchronized (lock) {
            int count = Math.min(length, text.length() - position);
            if (count <= 0) return -1;
            for (int i = 0; i < count; i++) buffer[offset + i] = text.charAt(position + i);
            position += count;
            return count;
        }
    }

    @Override public void close() {
        // The sequence is caller-owned and has no reader resource to release.
    }
}
