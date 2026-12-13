package com.intellij.openapi.editor.impl;

import com.intellij.openapi.editor.ReadOnlyModificationException;
import com.intellij.openapi.editor.ex.DocumentEx;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.Objects;
import javax.swing.text.*;

public class PreviewDocument extends UserDataHolderBase implements DocumentEx {
    private volatile long modificationStamp;
    private volatile boolean bulkUpdate;
    private volatile boolean readOnly;
    private final Runnable changed = potpourri.WindowPool.uiChangeNotifier();
    private final java.util.concurrent.CopyOnWriteArrayList<Runnable> writableListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override public boolean isInBulkUpdate() { return bulkUpdate; }
    @Override public void setInBulkUpdate(boolean enabled) { bulkUpdate = enabled; }
    final PlainDocument model = new PlainDocument() {
        @Override protected void fireInsertUpdate(javax.swing.event.DocumentEvent event) {
            modificationStamp++;
            super.fireInsertUpdate(event);
        }

        @Override protected void fireRemoveUpdate(javax.swing.event.DocumentEvent event) {
            modificationStamp++;
            super.fireRemoveUpdate(event);
        }
    };
    private final java.util.concurrent.CopyOnWriteArrayList<Runnable> contentResetListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    public PreviewDocument(CharSequence source) {
        setText(source);
        var owner = com.intellij.openapi.application.ApplicationManager.getApplication();
        model.setDocumentFilter(new DocumentFilter() {
            @Override public void insertString(FilterBypass bypass, int offset, String text, AttributeSet attributes)
                    throws BadLocationException {
                replace(bypass, offset, 0, text, attributes);
            }

            @Override public void remove(FilterBypass bypass, int offset, int length) throws BadLocationException {
                replace(bypass, offset, length, "", null);
            }

            @Override public void replace(FilterBypass bypass, int offset, int length, String text,
                                          AttributeSet attributes) throws BadLocationException {
                String previous = bypass.getDocument().getText(offset, length);
                String replacement = text == null ? "" : text;
                if (previous.equals(replacement)) return;
                if (readOnly) throw new ReadOnlyModificationException(PreviewDocument.this, "Preview document is read-only");
                EditorDocumentEvents.edit(owner, PreviewDocument.this, offset, previous, replacement, () -> {
                    bypass.replace(offset, length, replacement, attributes);
                    return null;
                });
            }
        });
        model.addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { changed.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { changed.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { changed.run(); }
        });
    }
    @Override public long getModificationStamp() { return modificationStamp; }

    @Override public boolean isWritable() { return !readOnly; }

    @Override public void setReadOnly(boolean value) {
        if (readOnly == value) return;
        readOnly = value;
        writableListeners.forEach(Runnable::run);
        changed.run();
    }

    void addWritableListener(Runnable listener) { writableListeners.add(listener); }
    void removeWritableListener(Runnable listener) { writableListeners.remove(listener); }
    public String getText() {
        try { return model.getText(0, model.getLength()); }
        catch (BadLocationException error) { throw new IllegalStateException(error); }
    }
    public int getTextLength() { return model.getLength(); }
    private Element root() { return model.getDefaultRootElement(); }
    public int getLineCount() { return root().getElementCount(); }
    public int getLineNumber(int offset) {
        return root().getElementIndex(Objects.checkIndex(offset, getTextLength() + 1));
    }
    private Element line(int index) { return root().getElement(Objects.checkIndex(index, getLineCount())); }
    public int getLineStartOffset(int index) { return line(index).getStartOffset(); }
    public int getLineEndOffset(int index) { return line(index).getEndOffset() - 1; }
    public int getLineSeparatorLength(int index) { return getLineEndOffset(index) < getTextLength() ? 1 : 0; }
    public void replaceString(int from, int to, CharSequence content) {
        Objects.checkFromToIndex(from, to, getTextLength());
        String value = content.toString().replace("\r\n", "\n").replace('\r', '\n');
        if (value.length() > 1048576 - (getTextLength() - (to - from)))
            throw new IllegalArgumentException("Preview document exceeds bridge limits");
        try { model.replace(from, to - from, value, null); }
        catch (BadLocationException error) { throw new IllegalArgumentException(error); }
    }
    public void insertString(int at, CharSequence value) { replaceString(at, at, value); }
    public void deleteString(int from, int to) { replaceString(from, to, ""); }
    public void setText(CharSequence text) {
        replaceString(0, getTextLength(), text);
        contentResetListeners.forEach(Runnable::run);
    }

    void addContentResetListener(Runnable listener) { contentResetListeners.add(listener); }
    void removeContentResetListener(Runnable listener) { contentResetListeners.remove(listener); }
}
