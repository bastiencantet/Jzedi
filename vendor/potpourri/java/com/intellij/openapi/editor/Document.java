package com.intellij.openapi.editor;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.impl.DocumentRanges;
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
    default RangeMarker createRangeMarker(int startOffset, int endOffset, boolean surviveOnExternalChange) {
        return DocumentRanges.get(this).create(startOffset, endOffset, surviveOnExternalChange);
    }
    default RangeMarker createRangeMarker(int startOffset, int endOffset) {
        return createRangeMarker(startOffset, endOffset, false);
    }
    default RangeMarker createRangeMarker(TextRange range) {
        return createRangeMarker(range.getStartOffset(), range.getEndOffset());
    }
    default void addDocumentListener(DocumentListener listener) { DocumentRanges.get(this).addListener(listener); }
    default void addDocumentListener(DocumentListener listener, Disposable parent) {
        DocumentRanges.get(this).addListener(listener, parent);
    }
    default void removeDocumentListener(DocumentListener listener) { DocumentRanges.get(this).removeListener(listener); }
    default RangeMarker createGuardedBlock(int startOffset, int endOffset) { return DocumentRanges.get(this).guard(startOffset, endOffset); }
    default void removeGuardedBlock(RangeMarker marker) { DocumentRanges.get(this).removeGuard(marker); }
    default RangeMarker getOffsetGuard(int offset) {
        return getRangeGuard(offset, offset);
    }
    default RangeMarker getRangeGuard(int startOffset, int endOffset) {
        return DocumentRanges.get(this).rangeGuard(startOffset, endOffset);
    }
    default void startGuardedBlockChecking() { DocumentRanges.get(this).startCheckingGuards(); }
    default void stopGuardedBlockChecking() { DocumentRanges.get(this).stopCheckingGuards(); }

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
