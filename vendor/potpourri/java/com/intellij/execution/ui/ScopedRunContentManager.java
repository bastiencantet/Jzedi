package com.intellij.execution.ui;

import com.intellij.execution.Executor;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import com.intellij.ui.content.impl.ContentManagerImpl;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.SwingUtilities;

final class ScopedRunContentManager implements RunContentManager, Disposable {
    private final Project project;
    private final com.intellij.openapi.application.Application owner = ApplicationManager.getApplication();
    private final ClassLoader loader = potpourri.WindowPool.pluginCallerLoader();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<ContentManager, ContentManagerListener> listeners = new IdentityHashMap<>();
    private ContentManager fallback;
    private RunContentDescriptor selected;
    private volatile boolean disposed;

    private record Entry(RunContentDescriptor descriptor, Executor executor, ContentManager manager, Content content,
                         ToolWindow toolWindow) {}

    private ScopedRunContentManager(Project project) { this.project = project; }

    static boolean owns(Project project) {
        var current = potpourri.WindowPool.currentWindowProject();
        return project != null && !project.isDisposed() && (current == null || current == project);
    }

    private boolean live() {
        return !disposed && !owner.isDisposed() && owns(project) && loader == potpourri.WindowPool.pluginCallerLoader();
    }

    private void runOnEdt(Runnable action) {
        if (!live()) throw new IllegalStateException("The run-content manager is closed");
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else owner.invokeAndWait(() -> {
            if (!live()) throw new IllegalStateException("The run-content manager is closed");
            action.run();
        });
    }

    @Override public synchronized List<RunContentDescriptor> getAllDescriptors() {
        return live() ? entries.stream().map(Entry::descriptor).filter(descriptor -> !descriptor.isDisposed()).toList() : List.of();
    }
    @Override public Collection<RunContentDescriptor> getRunContentDescriptors() { return getAllDescriptors(); }
    @Override public synchronized RunContentDescriptor getSelectedContent() {
        return live() && selected != null && !selected.isDisposed() ? selected : null;
    }
    @Override public void registerRunContentDescriptor(RunContentDescriptor descriptor) {
        runOnEdt(() -> {
            synchronized (this) {
                if (descriptor.isDisposed()) throw new IllegalArgumentException("The run content is disposed");
                if (find(descriptor) == null) entries.add(new Entry(descriptor, null, null, null, null));
            }
        });
    }

    private Entry find(RunContentDescriptor descriptor) {
        for (var entry : entries) if (entry.descriptor == descriptor) return entry;
        return null;
    }
    private Entry find(Content content) {
        for (var entry : entries) if (entry.content == content) return entry;
        return null;
    }

    private static boolean ended(RunContentDescriptor descriptor) {
        return descriptor.getProcessHandler() == null || descriptor.getProcessHandler().isProcessTerminated();
    }

    @Override public synchronized RunContentDescriptor getReuseContent(ExecutionEnvironment environment) {
        if (!live() || environment.getProject() != project) return null;
        var requested = environment.getContentToReuse();
        if (requested != null && find(requested) != null && ended(requested) && !requested.isContentReuseProhibited())
            return requested;
        String configName = environment.getRunProfile().getName();
        for (int i = entries.size() - 1; i >= 0; i--) {
            var entry = entries.get(i);
            var candidate = entry.descriptor;
            if (entry.executor != null && entry.executor.getId().equals(environment.getExecutor().getId())
                    && !candidate.isDisposed() && !candidate.isContentReuseProhibited() && ended(candidate)
                    && Objects.equals(configName, candidate.getRunConfigurationName())) return candidate;
        }
        return null;
    }

    @Override public synchronized RunContentDescriptor findContentDescriptor(Executor executor, ProcessHandler handler) {
        if (!live() || handler == null) return null;
        for (var entry : entries) {
            if (entry.descriptor.getProcessHandler() == handler && (executor == null || matches(entry, executor)))
                return entry.descriptor;
        }
        return null;
    }

    private static boolean matches(Entry entry, Executor executor) {
        return entry.executor != null && entry.executor.getId().equals(executor.getId());
    }

    @Override public void showRunContent(Executor executor, RunContentDescriptor descriptor) { showRunContent(executor, descriptor, null); }
    @Override public void showRunContent(Executor executor, RunContentDescriptor descriptor, RunContentDescriptor reuse) {
        runOnEdt(() -> show(executor, descriptor, reuse));
    }

    private synchronized void show(Executor executor, RunContentDescriptor descriptor, RunContentDescriptor reuse) {
        Objects.requireNonNull(executor);
        if (descriptor.isDisposed()) throw new IllegalArgumentException("The run content is disposed");
        var already = find(descriptor);
        if (already != null && already.content != null) {
            if (!matches(already, executor)) throw new IllegalArgumentException("The run content uses a different executor");
            bringToFront(already);
            return;
        }
        if (already != null) entries.remove(already);
        ToolWindow window = windowFor(executor, descriptor);
        ContentManager manager = descriptor.isHiddenContent() ? null : window == null ? fallback() : window.getContentManager();
        Content content = null;
        if (manager != null) {
            listen(manager);
            var previous = find(reuse);
            if (previous != null && previous.manager == manager && previous.content != null && matches(previous, executor)
                    && ended(reuse) && !reuse.isContentReuseProhibited() && reuse.getReusePolicy().canBeReusedBy(descriptor)) {
                content = previous.content;
                entries.remove(previous);
                if (selected == reuse) selected = null;
                reuse.setAttachedContent(null);
                project.getMessageBus().syncPublisher(TOPIC).contentRemoved(reuse, previous.executor);
                Disposer.dispose(reuse);
            } else {
                content = manager.getFactory().createContent(descriptor.getComponent(), descriptor.getDisplayName(), true);
                content.setShouldDisposeContent(false);
            }
            content.setComponent(descriptor.getComponent());
            content.setDisplayName(descriptor.getDisplayName());
            var focus = descriptor.getPreferredFocusComputable();
            content.setPreferredFocusableComponent(focus == null ? null : focus.compute());
            content.putUserData(RunContentDescriptor.DESCRIPTOR_KEY, descriptor);
        }
        var entry = new Entry(descriptor, executor, manager, content, window);
        entries.add(entry);
        descriptor.setAttachedContent(content);
        if (content != null) {
            if (manager.getIndexOfContent(content) < 0) manager.addContent(content);
            if (descriptor.isSelectContentWhenAdded()) select(entry, descriptor.isAutoFocusContent());
        }
        if (descriptor.isActivateToolWindowWhenAdded() && window != null)
            window.activate(descriptor.getActivationCallback(), descriptor.isAutoFocusContent());
    }

    private ContentManager fallback() {
        if (fallback == null) fallback = new ContentManagerImpl(() -> true, true, project);
        return fallback;
    }
    private ToolWindow windowFor(Executor executor, RunContentDescriptor descriptor) {
        String id = descriptor.getContentToolWindowId();
        var toolWindow = ToolWindowManager.getInstance(project).getToolWindow(id == null ? executor.getToolWindowId() : id);
        return toolWindow != null && !toolWindow.isDisposed() ? toolWindow : null;
    }

    private void listen(ContentManager manager) {
        if (listeners.containsKey(manager)) return;
        var listener = new ContentManagerListener() {
            @Override public void selectionChanged(ContentManagerEvent event) {
                if (event.getOperation() != ContentManagerEvent.ContentOperation.add) return;
                synchronized (ScopedRunContentManager.this) {
                    var entry = find(event.getContent());
                    if (entry != null) publishSelection(entry);
                }
            }
            @Override public void contentRemoveQuery(ContentManagerEvent event) {
                synchronized (ScopedRunContentManager.this) {
                    var entry = find(event.getContent());
                    if (entry != null && !canClose(entry.descriptor)) event.consume();
                }
            }
            @Override public void contentRemoved(ContentManagerEvent event) {
                synchronized (ScopedRunContentManager.this) {
                    var entry = find(event.getContent());
                    if (entry != null) retire(entry);
                }
            }
        };
        manager.addContentManagerListener(listener);
        listeners.put(manager, listener);
    }

    private void publishSelection(Entry entry) {
        if (selected == entry.descriptor) return;
        selected = entry.descriptor;
        project.getMessageBus().syncPublisher(TOPIC).contentSelected(entry.descriptor, entry.executor);
    }

    private void select(Entry entry, boolean focus) {
        if (entry.content != null) {
            entry.manager.setSelectedContent(entry.content, focus);
            publishSelection(entry);
        }
    }

    @Override public void selectRunContent(RunContentDescriptor descriptor) {
        runOnEdt(() -> {
            synchronized (this) {
                var entry = find(descriptor);
                if (entry != null) select(entry, descriptor.isAutoFocusContent());
            }
        });
    }
    @Override public void hideRunContent(Executor executor, RunContentDescriptor descriptor) {
        runOnEdt(() -> {
            synchronized (this) {
                var entry = find(descriptor);
                if (entry != null && matches(entry, executor) && entry.toolWindow != null) entry.toolWindow.hide();
            }
        });
    }
    @Override public void toFrontRunContent(Executor executor, RunContentDescriptor descriptor) {
        runOnEdt(() -> {
            synchronized (this) {
                var entry = find(descriptor);
                if (entry != null && matches(entry, executor)) bringToFront(entry);
            }
        });
    }
    @Override public void toFrontRunContent(Executor executor, ProcessHandler handler) {
        var descriptor = findContentDescriptor(executor, handler);
        if (descriptor != null) toFrontRunContent(executor, descriptor);
    }
    private void bringToFront(Entry entry) {
        select(entry, entry.descriptor.isAutoFocusContent());
        if (entry.toolWindow != null && !entry.toolWindow.isDisposed())
            entry.toolWindow.activate(entry.descriptor.getActivationCallback(), entry.descriptor.isAutoFocusContent());
    }

    private static boolean canClose(RunContentDescriptor descriptor) {
        if (ended(descriptor)) return true;
        var handler = descriptor.getProcessHandler();
        if (handler.isSilentlyDestroyOnClose()) { handler.destroyProcess(); return true; }
        if (handler.detachIsDefault()) { handler.detachProcess(); return true; }
        return false;
    }

    @Override public boolean removeRunContent(Executor executor, RunContentDescriptor descriptor) {
        var removed = new java.util.concurrent.atomic.AtomicBoolean();
        runOnEdt(() -> {
            synchronized (this) {
                var entry = find(descriptor);
                if (entry == null || entry.executor != null && !matches(entry, executor)) return;
                if (entry.content != null) removed.set(entry.manager.removeContent(entry.content, true));
                else if (canClose(descriptor)) { retire(entry); removed.set(true); }
            }
        });
        return removed.get();
    }

    private void retire(Entry entry) {
        entries.remove(entry);
        if (selected == entry.descriptor) selected = null;
        entry.descriptor.setAttachedContent(null);
        try {
            if (entry.executor != null && !project.isDisposed())
                project.getMessageBus().syncPublisher(TOPIC).contentRemoved(entry.descriptor, entry.executor);
        } finally { Disposer.dispose(entry.descriptor); }
    }

    @Override public synchronized ToolWindow getToolWindowByDescriptor(RunContentDescriptor descriptor) {
        var entry = live() ? find(descriptor) : null;
        return entry == null ? null : entry.toolWindow;
    }
    @Override public String getContentDescriptorToolWindowId(RunConfiguration configuration) {
        return configuration.getProject() == project && configuration instanceof com.intellij.openapi.util.UserDataHolder holder
                ? holder.getUserData(RunContentDescriptor.CONTENT_TOOL_WINDOW_ID_KEY) : null;
    }
    @Override public String getToolWindowIdByEnvironment(ExecutionEnvironment environment) {
        if (environment.getProject() != project) return null;
        var target = environment.getContentToReuse();
        if (target != null && target.getContentToolWindowId() != null) return target.getContentToolWindowId();
        var id = environment.getRunProfile() instanceof RunConfiguration configuration
                ? getContentDescriptorToolWindowId(configuration) : null;
        return id == null ? environment.getExecutor().getToolWindowId() : id;
    }

    @Override public void dispose() {
        List<Entry> remaining;
        synchronized (this) {
            if (disposed) return;
            disposed = true;
            remaining = List.copyOf(entries);
            entries.clear();
            selected = null;
        }
        Runnable cleanup = () -> {
            listeners.forEach(ContentManager::removeContentManagerListener);
            listeners.clear();
            for (var entry : remaining) {
                try {
                    if (!ended(entry.descriptor)) entry.descriptor.getProcessHandler().destroyProcess();
                    if (entry.manager != null && !entry.manager.isDisposed()) entry.manager.removeContent(entry.content, true);
                } finally { Disposer.dispose(entry.descriptor); }
            }
            if (fallback != null) Disposer.dispose(fallback);
        };
        if (SwingUtilities.isEventDispatchThread()) cleanup.run();
        else SwingUtilities.invokeLater(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try { thread.setContextClassLoader(loader); cleanup.run(); }
            finally { thread.setContextClassLoader(previous); }
        });
    }
}
