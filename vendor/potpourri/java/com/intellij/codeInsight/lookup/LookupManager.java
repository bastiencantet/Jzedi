package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.CompletionService;
import com.intellij.codeInsight.completion.CompletionSession;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.lookup.impl.LookupImpl;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Pair;
import com.intellij.psi.PsiDocumentManager;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import potpourri.WindowPool;

public abstract class LookupManager {
    public static final String PROP_ACTIVE_LOOKUP = "activeLookup";

    public static LookupManager getInstance(Project project) {
        if (Objects.requireNonNull(project).isDisposed()) throw new IllegalStateException("The lookup project is closed");
        var worker = WindowPool.currentWindowProject();
        if (worker != null && worker != project) throw new IllegalArgumentException("The lookup project belongs to another worker");
        return project.getService(ScopedManager.class);
    }

    public static LookupEx getActiveLookup(Editor editor) {
        if (editor == null || editor.isDisposed()) return null;
        var project = editor.getProject();
        var manager = project == null || project.isDisposed() ? null
                : ApplicationManager.projectServiceIfCreated(ScopedManager.class, project);
        var lookup = manager == null ? null : manager.getActiveLookup();
        return lookup == null || lookup.getEditor() != editor ? null : lookup;
    }

    public LookupEx showLookup(Editor editor, LookupElement... items) { return showLookup(editor, items, ""); }
    public LookupEx showLookup(Editor editor, LookupElement[] items, String prefix) {
        return showLookup(editor, items, prefix, new DefaultArranger(false));
    }

    public abstract LookupEx showLookup(Editor editor, LookupElement[] items, String prefix, LookupArranger arranger);
    public abstract void hideActiveLookup();
    public abstract LookupEx getActiveLookup();
    public abstract void addPropertyChangeListener(PropertyChangeListener listener);
    public abstract void addPropertyChangeListener(PropertyChangeListener listener, Disposable parent);
    public abstract void removePropertyChangeListener(PropertyChangeListener listener);
    public abstract Lookup createLookup(Editor editor, LookupElement[] items, String prefix, LookupArranger arranger);

    public static void hideActiveLookup(Project project) {
        if (project == null || project.isDisposed()) return;
        var manager = ApplicationManager.projectServiceIfCreated(ScopedManager.class, project);
        if (manager != null) manager.hideActiveLookup();
    }

    /** Disconnects lookup state when an editor is no longer available. */
    public static void editorReleased(Editor editor) {
        com.intellij.codeInsight.AutoPopupController.typingFinished(editor, false);
        var project = editor.getProject();
        if (project == null || project.isDisposed()) return;
        var manager = ApplicationManager.projectServiceIfCreated(ScopedManager.class, project);
        if (manager == null) return;
        var lookup = manager.active.get();
        if (lookup != null && lookup.getEditor() == editor) lookup.retire();
    }

    public static LookupEx showCompletion(Editor editor, CompletionSession session) {
        var manager = (ScopedManager) getInstance(editor.getProject());
        return manager.showCompletionSession(editor, session);
    }

    private static final class DefaultArranger extends LookupArranger {
        private final boolean completion;
        DefaultArranger(boolean completion) { this.completion = completion; }
        @Override public Pair<java.util.List<LookupElement>, Integer> arrangeItems(Lookup lookup, boolean onExplicitAction) {
            return Pair.create(getMatchingItems(), 0);
        }
        @Override public LookupArranger createEmptyCopy() { return new DefaultArranger(completion); }
        @Override public boolean isCompletion() { return completion; }
    }

    private static final class ScopedManager extends LookupManager implements Disposable {
        private final Project project;
        private final Application owner = ApplicationManager.getApplication();
        private final ClassLoader loader = WindowPool.pluginCallerLoader();
        private final AtomicReference<LookupImpl> active = new AtomicReference<>();
        private final PropertyChangeSupport properties = new PropertyChangeSupport(this);
        private final Runnable disconnect;
        private volatile boolean disposed;

        private ScopedManager(Project project) {
            this.project = project;
            disconnect = Disposer.registerWithDisposal(project, this::dispose);
        }

        @Override public LookupEx showLookup(Editor editor, LookupElement[] items, String prefix, LookupArranger arranger) {
            var result = new AtomicReference<LookupEx>();
            onEdt(() -> result.set(activate(build(editor, items, prefix, arranger))));
            return result.get();
        }

        @Override public Lookup createLookup(Editor editor, LookupElement[] items, String prefix, LookupArranger arranger) {
            var result = new AtomicReference<Lookup>();
            onEdt(() -> result.set(build(editor, items, prefix, arranger)));
            return result.get();
        }

        private LookupImpl build(Editor editor, LookupElement[] items, String prefix, LookupArranger arranger) {
            checkEditor(editor);
            Objects.requireNonNull(items);
            Objects.requireNonNull(prefix);
            var file = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
            var service = CompletionService.getCompletionService();
            var session = file == null ? null : service.collectLookupItems(
                    CompletionService.parametersAtCaret(editor, file, CompletionType.BASIC, false), prefix, items);
            return new LookupImpl(editor, session, items, prefix, arranger, this::released);
        }

        private LookupEx showCompletionSession(Editor editor, CompletionSession session) {
            var result = new AtomicReference<LookupEx>();
            onEdt(() -> {
                checkEditor(editor);
                if (session.getParameters().getEditor() != editor)
                    throw new IllegalArgumentException("The completion query belongs to a different editor");
                if (!session.isCurrent() || session.getResults().isEmpty()) return;
                result.set(activate(new LookupImpl(editor, session, LookupElement.EMPTY_ARRAY, session.getPrefix(),
                        new DefaultArranger(true), this::released)));
            });
            return result.get();
        }

        private void checkEditor(Editor editor) {
            if (disposed || project.isDisposed() || owner.isDisposed()) throw new IllegalStateException("The lookup project is closed");
            if (editor.isDisposed() || editor.getProject() != project)
                throw new IllegalArgumentException("The editor does not belong to this lookup project");
        }

        private LookupEx activate(LookupImpl next) {
            if (!next.isCurrent() || next.getItems().isEmpty() || disposed) {
                next.dispose();
                return null;
            }
            var previous = active.getAndSet(next);
            try {
                if (previous != null) previous.hideLookup(false);
                publish(previous, next);
                if (active.get() == next && next.showLookup()) return next;
            } catch (RuntimeException | Error failure) {
                try { next.dispose(); }
                catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
                throw failure;
            }
            next.dispose();
            return null;
        }

        private void publish(Lookup oldLookup, Lookup newLookup) {
            if (disposed || project.isDisposed() || owner.isDisposed() || WindowPool.isWindowDisposed(loader)) return;
            properties.firePropertyChange(PROP_ACTIVE_LOOKUP, oldLookup, newLookup);
            project.getMessageBus().syncPublisher(LookupManagerListener.TOPIC).activeLookupChanged(oldLookup, newLookup);
        }

        private void released(LookupImpl lookup) {
            if (active.compareAndSet(lookup, null)) publish(lookup, null);
        }

        @Override public LookupEx getActiveLookup() {
            if (disposed || ApplicationManager.getApplication() != owner) return null;
            var value = active.get();
            if (value == null || value.isCurrent()) return value;
            if (SwingUtilities.isEventDispatchThread()) value.hideLookup(false);
            else owner.invokeLater(() -> value.hideLookup(false));
            return null;
        }

        @Override public void hideActiveLookup() {
            onEdt(() -> {
                var current = active.get();
                if (current != null) current.hideLookup(false);
            });
        }

        @Override public void addPropertyChangeListener(PropertyChangeListener listener) {
            if (!disposed) properties.addPropertyChangeListener(listener);
        }

        @Override public void addPropertyChangeListener(PropertyChangeListener listener, Disposable parent) {
            addPropertyChangeListener(listener);
            try { Disposer.register(parent, () -> removePropertyChangeListener(listener)); }
            catch (RuntimeException | Error failure) {
                removePropertyChangeListener(listener);
                throw failure;
            }
        }

        @Override public void removePropertyChangeListener(PropertyChangeListener listener) {
            properties.removePropertyChangeListener(listener);
        }

        @Override public void dispose() {
            if (disposed) return;
            disposed = true;
            var previous = active.getAndSet(null);
            if (previous != null) previous.retire();
            for (var listener : properties.getPropertyChangeListeners()) properties.removePropertyChangeListener(listener);
            disconnect.run();
        }

        private void onEdt(Runnable operation) {
            if (ApplicationManager.getApplication() != owner)
                throw new IllegalStateException("The lookup manager belongs to another worker");
            if (SwingUtilities.isEventDispatchThread()) operation.run();
            else owner.invokeAndWait(operation);
        }
    }
}
