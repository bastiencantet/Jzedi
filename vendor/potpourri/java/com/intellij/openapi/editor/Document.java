package com.intellij.openapi.editor;

import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;

public interface Document extends UserDataHolder {
    String getText();
    default long getModificationStamp() {
        throw new UnsupportedOperationException("The document does not expose a modification stamp");
    }
    default String getText(TextRange range) { return range.substring(getText()); }
    default int getTextLength() { return getText().length(); }
    default CharSequence getCharsSequence() { return getText(); }
    default CharSequence getImmutableCharSequence() { return getText(); }
    default char[] getChars() { return getText().toCharArray(); }
    int getLineCount();
    int getLineNumber(int offset);
    int getLineStartOffset(int line);
    int getLineEndOffset(int line);
    int getLineSeparatorLength(int line);
    // A snapshot does not participate in batched native editor notifications.
    default boolean isInBulkUpdate() { return false; }
    default void setInBulkUpdate(boolean enabled) {}
    default boolean isWritable() { return false; }
    default void setReadOnly(boolean readOnly) {
        if (!readOnly) throw readOnly();
    }
    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("Jzedi editor snapshots are read-only");
    }
    default void replaceString(int from, int to, CharSequence text) { throw readOnly(); }
    default void insertString(int at, CharSequence text) { throw readOnly(); }
    default void deleteString(int from, int to) { throw readOnly(); }
    default void setText(CharSequence text) { throw readOnly(); }
}
