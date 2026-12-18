package com.intellij.execution.ui;

import com.intellij.execution.ui.layout.PlaceInGrid;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerListener;
import com.intellij.ui.content.impl.ContentManagerImpl;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.JComponent;

public final class LocalRunnerLayoutUi implements RunnerLayoutUi, Disposable {
    private static final Key<String> ID = Key.create("bridge.runnerLayout.contentId");
    private final ContentManager manager;

    public LocalRunnerLayoutUi(Project project) { manager = new ContentManagerImpl(() -> true, true, project); }
    @Override public ContentManager getContentManager() { return manager; }
    @Override public Content addContent(Content content) { manager.addContent(content); return content; }
    @Override public Content addContent(Content content, int index, PlaceInGrid place, boolean minimized) {
        Objects.requireNonNull(place);
        var selected = manager.getSelectedContent();
        manager.addContent(content, index >= 0 && index < manager.getContentCount() ? index : -1);
        if (!minimized) manager.setSelectedContent(content);
        else if (selected != null) manager.setSelectedContent(selected);
        return content;
    }
    @Override public Content createContent(String id, JComponent component, String name, Icon icon, JComponent focus) {
        var content = manager.getFactory().createContent(component, name, true);
        content.putUserData(ID, id);
        content.setPreferredFocusableComponent(focus);
        return content;
    }
    @Override public boolean removeContent(Content content, boolean dispose) { return manager.removeContent(content, dispose); }
    @Override public Content findContent(String id) {
        for (var content : getContents()) if (Objects.equals(id, content.getUserData(ID))) return content;
        return null;
    }
    @Override public ActionCallback selectAndFocus(Content content, boolean focus, boolean forced) {
        return selectAndFocus(content, focus, forced, false);
    }
    @Override public ActionCallback selectAndFocus(Content content, boolean focus, boolean forced, boolean implicit) {
        if (manager.isDisposed() || manager.getIndexOfContent(content) < 0) return ActionCallback.REJECTED;
        manager.setSelectedContent(content, focus);
        return ActionCallback.DONE;
    }
    @Override public RunnerLayoutUi addListener(ContentManagerListener listener, Disposable parent) {
        manager.addContentManagerListener(listener);
        if (!Disposer.tryRegister(parent, () -> manager.removeContentManagerListener(listener)))
            manager.removeContentManagerListener(listener);
        return this;
    }
    @Override public void removeListener(ContentManagerListener listener) { manager.removeContentManagerListener(listener); }
    @Override public JComponent getComponent() { return manager.getComponent(); }
    @Override public boolean isDisposed() { return manager.isDisposed(); }
    @Override public void updateActionsNow() { getComponent().revalidate(); getComponent().repaint(); }
    @Override public Content[] getContents() { return manager.getContents(); }
    @Override public void dispose() { Disposer.dispose(manager); }
}
