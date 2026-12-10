package com.intellij.ui.content;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.UiDataProvider;
import javax.swing.JComponent;

public interface ContentManager extends Disposable {
    void addContent(Content content);
    void addContent(Content content, int index);
    boolean removeContent(Content content, boolean dispose);
    default void removeAllContents(boolean dispose) {
        for (var content : getContents()) removeContent(content, dispose);
    }
    Content[] getContents();
    int getContentCount();
    Content getContent(int index);
    Content getContent(JComponent component);
    int getIndexOfContent(Content content);
    Content getSelectedContent();
    void setSelectedContent(Content content);
    void setSelectedContent(Content content, boolean requestFocus);
    boolean isSelected(Content content);
    JComponent getComponent();
    default boolean isDisposed() { return false; }
    void addContentManagerListener(ContentManagerListener listener);
    void removeContentManagerListener(ContentManagerListener listener);
    void addUiDataProvider(UiDataProvider provider);
    default ContentFactory getFactory() { return ContentFactory.getInstance(); }
}
