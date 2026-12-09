package com.intellij.ui.content;

public interface ContentManager {
    void addContent(Content content);
    default ContentFactory getFactory() { return ContentFactory.getInstance(); }
}
