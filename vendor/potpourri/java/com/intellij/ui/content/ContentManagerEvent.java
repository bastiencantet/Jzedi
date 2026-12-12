package com.intellij.ui.content;

import java.util.EventObject;

public final class ContentManagerEvent extends EventObject {
    public enum ContentOperation { add, remove, undefined }

    private final Content content;
    private final int index;
    private final ContentOperation operation;
    private boolean consumed;

    public ContentManagerEvent(ContentManager source, Content content, int index, ContentOperation operation) {
        super(source);
        this.content = content;
        this.index = index;
        this.operation = operation;
    }

    public boolean isConsumed() { return consumed; }
    public void consume() { consumed = true; }
    public Content getContent() { return content; }
    public int getIndex() { return index; }
    public ContentOperation getOperation() { return operation; }
    public ContentManager getContentManager() { return (ContentManager) getSource(); }
}
