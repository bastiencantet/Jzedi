package com.intellij.execution.ui;

import com.intellij.execution.ui.layout.PlaceInGrid;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerListener;
import javax.swing.Icon;
import javax.swing.JComponent;

public interface RunnerLayoutUi {
    ContentManager getContentManager();
    Content addContent(Content content);
    Content addContent(Content content, int index, PlaceInGrid place, boolean minimized);
    Content createContent(String id, JComponent component, String name, Icon icon, JComponent focus);
    boolean removeContent(Content content, boolean dispose);
    Content findContent(String id);
    ActionCallback selectAndFocus(Content content, boolean requestFocus, boolean forced);
    ActionCallback selectAndFocus(Content content, boolean requestFocus, boolean forced, boolean implicit);
    RunnerLayoutUi addListener(ContentManagerListener listener, Disposable parent);
    void removeListener(ContentManagerListener listener);
    JComponent getComponent();
    boolean isDisposed();
    void updateActionsNow();
    Content[] getContents();
}
