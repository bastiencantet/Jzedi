package com.intellij.ui.content;

public interface ContentManager {
    void addContent(Content content);
    Content[] getContents();
    int getContentCount();
    Content getContent(int index);
    Content getSelectedContent();
    void setSelectedContent(Content content);
    default ContentFactory getFactory() { return ContentFactory.getInstance(); }
}
