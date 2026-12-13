package com.intellij.ui.content.impl;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.content.*;
import java.awt.BorderLayout;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.*;

import static com.intellij.ui.content.ContentManagerEvent.ContentOperation;

public class ContentManagerImpl implements ContentManager {
    private final ContentUI ui;
    private final boolean canCloseContents;
    private final Project project;
    private final Runnable changed = potpourri.WindowPool.uiChangeNotifier();
    private final java.util.function.Consumer<JComponent> retireComponent;
    private final List<Content> contents = new ArrayList<>();
    private final List<ContentManagerListener> listeners = new ArrayList<>();
    private final List<UiDataProvider> providers = new ArrayList<>();
    private final ManagerPanel component = new ManagerPanel();
    private final JPanel header = new JPanel();
    private final JPanel body;
    private JComponent displayedComponent;
    private JComponent displayedToolbar;
    private Content selected;
    private Content displayedContent;
    private final PropertyChangeListener changes = event -> {
        String property = event.getPropertyName();
        if (event.getSource() != selected && !"tabName".equals(property) && !"displayName".equals(property)) return;
        if ("actions".equals(property)) displayedContent = null;
        updateComponent();
    };
    private volatile boolean disposed;

    public ContentManagerImpl(ContentUI ui, boolean canCloseContents, Project project) {
        this(ui, canCloseContents, project, component -> {});
    }

    public ContentManagerImpl(ContentUI ui, boolean canCloseContents, Project project,
                              java.util.function.Consumer<JComponent> retireComponent) {
        this.ui = Objects.requireNonNull(ui);
        this.retireComponent = Objects.requireNonNull(retireComponent);
        this.canCloseContents = canCloseContents;
        this.project = project;
        if (ui.isTabbed()) {
            body = new com.intellij.ui.TabbedPaneWrapper.TabWrapper();
            component.add(header, BorderLayout.NORTH);
            component.add(body, BorderLayout.CENTER);
        } else {
            body = component;
        }
    }

    private final class ManagerPanel extends JPanel implements UiDataProvider {
        ManagerPanel() { super(new BorderLayout()); }

        public void uiDataSnapshot(DataSink sink) {
            for (var provider : List.copyOf(providers)) provider.uiDataSnapshot(sink);
            sink.set(PlatformDataKeys.CONTENT_MANAGER, ContentManagerImpl.this);
            if (!contents.isEmpty()) sink.set(PlatformDataKeys.NONEMPTY_CONTENT_MANAGER, ContentManagerImpl.this);
            sink.set(CommonDataKeys.PROJECT, project);
        }
    }

    public JComponent getComponent() { return component; }
    public boolean canCloseAllContents() { return canCloseContents; }
    public List<AnAction> getAdditionalPopupActions(Content content) { return List.of(); }

    public void addContent(Content content) { addContent(content, contents.size()); }

    public void addContent(Content content, int index) {
        Objects.requireNonNull(content);
        if (disposed || contents.contains(content)) throw new IllegalStateException("Cannot add content");
        if (index == -1) index = contents.size();
        contents.add(index, content);
        if (content instanceof ContentImpl item) item.addChangeListener(changes);
        var event = new ContentManagerEvent(this, content, index, ContentOperation.add);
        for (var listener : List.copyOf(listeners)) listener.contentAdded(event);
        if (selected == null && contents.contains(content)) setSelectedContent(content);
        else updateComponent();
    }

    public boolean removeContent(Content content, boolean dispose) {
        int index = contents.indexOf(content);
        if (index < 0) return false;
        var query = new ContentManagerEvent(this, content, index, ContentOperation.undefined);
        for (var listener : List.copyOf(listeners)) {
            listener.contentRemoveQuery(query);
            if (query.isConsumed()) return false;
        }
        // Query listeners may change the other tabs before allowing this removal.
        index = contents.indexOf(content);
        if (index < 0) return false;
        contents.remove(index);
        if (content instanceof ContentImpl item) item.removeChangeListener(changes);
        boolean wasSelected = selected == content;
        if (wasSelected) selected = null;
        try {
            if (wasSelected) notifySelection(content, index, ContentOperation.remove);
            var event = new ContentManagerEvent(this, content, index, ContentOperation.remove);
            for (var listener : List.copyOf(listeners)) listener.contentRemoved(event);
        } finally {
            if (dispose) {
                try {
                    if (content instanceof ContentImpl item && item.disposesComponent()) {
                        var root = item.getComponent();
                        if (contents.stream().noneMatch(tab -> tab.getComponent() == root))
                            retireComponent.accept(root);
                    }
                } finally {
                    Disposer.dispose(content);
                }
            }
            if (wasSelected && selected == null && !contents.isEmpty() && !disposed)
                setSelectedContent(contents.get(Math.min(index, contents.size() - 1)));
            else updateComponent();
        }
        return true;
    }

    public Content[] getContents() { return contents.toArray(Content[]::new); }
    public int getContentCount() { return contents.size(); }
    public Content getContent(int index) { return index >= 0 && index < contents.size() ? contents.get(index) : null; }

    public Content getContent(JComponent component) {
        for (var content : contents) if (content.getComponent() == component) return content;
        return null;
    }

    public int getIndexOfContent(Content content) { return contents.indexOf(content); }
    public Content getSelectedContent() { return selected; }
    public boolean isSelected(Content content) { return content != null && selected == content; }
    public void setSelectedContent(Content content) { setSelectedContent(content, false); }

    public void setSelectedContent(Content content, boolean requestFocus) {
        int index = contents.indexOf(content);
        if (index < 0) throw new IllegalArgumentException("Unknown content");
        if (selected != content) {
            var previous = selected;
            selected = content;
            updateComponent();
            if (previous != null) notifySelection(previous, contents.indexOf(previous), ContentOperation.remove);
            if (selected == content) notifySelection(content, contents.indexOf(content), ContentOperation.add);
        }
        var focus = content.getPreferredFocusableComponent();
        if (requestFocus && selected == content && focus != null) focus.requestFocusInWindow();
    }

    private void notifySelection(Content content, int index, ContentOperation operation) {
        var event = new ContentManagerEvent(this, content, index, operation);
        for (var listener : List.copyOf(listeners)) listener.selectionChanged(event);
    }

    private void updateComponent() {
        if (ui.isTabbed()) {
            header.removeAll();
            var group = new ButtonGroup();
            for (var content : contents) {
                var tab = new JToggleButton(content.getTabName(), isSelected(content));
                tab.addActionListener(event -> setSelectedContent(content));
                group.add(tab);
                header.add(tab);
            }
            if (canCloseContents && selected != null && selected.isCloseable()) {
                var current = selected;
                var close = new JButton("Close " + current.getTabName());
                close.addActionListener(event -> removeContent(current, true));
                header.add(close);
            }
        }
        JComponent selectedComponent = selected == null ? null : selected.getComponent();
        if (displayedComponent != selectedComponent) {
            if (displayedComponent != null) body.remove(displayedComponent);
            displayedComponent = selectedComponent;
            if (displayedComponent != null) body.add(displayedComponent, BorderLayout.CENTER);
        }
        if (displayedContent != selected) {
            if (displayedToolbar != null) body.remove(displayedToolbar);
            displayedContent = selected;
            displayedToolbar = null;
            if (selected != null && selected.getActions() != null) {
                var toolbar = ActionManager.getInstance().createActionToolbar(selected.getPlace(), selected.getActions(), true);
                toolbar.setTargetComponent(selected.getActionsContextComponent() == null
                    ? component : selected.getActionsContextComponent());
                displayedToolbar = toolbar.getComponent();
                body.add(displayedToolbar, BorderLayout.NORTH);
            }
        }
        component.revalidate();
        component.repaint();
        changed.run();
    }

    public void addContentManagerListener(ContentManagerListener listener) { listeners.add(listener); }
    public void removeContentManagerListener(ContentManagerListener listener) { listeners.remove(listener); }
    public void addUiDataProvider(UiDataProvider provider) { providers.add(provider); }

    @Override public boolean isDisposed() { return disposed; }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        listeners.clear();
        providers.clear();
        selected = null;
        for (var content : getContents()) removeContent(content, true);
        updateComponent();
    }
}
