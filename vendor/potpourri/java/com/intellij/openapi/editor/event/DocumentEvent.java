package com.intellij.openapi.editor.event;

import com.intellij.openapi.editor.Document;

public final class DocumentEvent extends java.util.EventObject {
    private final int offset;
    private final String oldFragment;
    private final String newFragment;

    public DocumentEvent(Document document, int offset, String oldFragment, String newFragment) {
        super(document);
        this.offset = offset;
        this.oldFragment = oldFragment;
        this.newFragment = newFragment;
    }

    public Document getDocument() { return (Document)getSource(); }
    public int getOffset() { return offset; }
    public int getOldLength() { return oldFragment.length(); }
    public int getNewLength() { return newFragment.length(); }
    public CharSequence getOldFragment() { return oldFragment; }
    public CharSequence getNewFragment() { return newFragment; }
}
