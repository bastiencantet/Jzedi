package com.intellij.codeInsight;

import com.intellij.codeInsight.completion.CompletionService;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.swing.SwingUtilities;
import potpourri.WindowPool;

public abstract class AutoPopupController {
    public static final Key<Boolean> ALWAYS_AUTO_POPUP = Key.create("ALWAYS_AUTO_POPUP");
    public static final Key<Boolean> SHOW_BOTTOM_PANEL_IN_LOOKUP_UI = Key.create("SHOW_BOTTOM_PANEL_IN_LOOKUP_UI");
    public static final Key<Boolean> ALLOW_AUTO_POPUP_FOR_SLASHES_IN_PATHS = Key.create("ALLOW_AUTO_POPUP_FOR_SLASHES_IN_PATHS");
    public static final Key<Boolean> NO_ADS = Key.create("NO_ADS");
    public static final Key<Boolean> AUTO_POPUP_ON_FOCUS_GAINED = Key.create("AUTO_POPUP_ON_FOCUS_GAINED");

    public static AutoPopupController getInstance(Project project) {
        if (Objects.requireNonNull(project).isDisposed()) throw new IllegalStateException("The completion project is closed");
        var worker = WindowPool.currentWindowProject();
        if (worker != null && worker != project) throw new IllegalArgumentException("The completion project belongs to another worker");
        return project.getService(ScopedController.class);
    }

    /** Updates a queued request to the document revision produced by the typing command. */
    public static void typingFinished(Editor editor, boolean completed) {
        var project = editor.getProject();
        if (project == null || project.isDisposed()) return;
        var controller = ApplicationManager.projectServiceIfCreated(ScopedController.class, project);
        if (controller != null) controller.afterTyping(editor, completed);
    }

    public final void scheduleAutoPopup(Editor editor) { scheduleAutoPopup(editor, null); }
    public final void scheduleAutoPopup(Editor editor, Condition<? super PsiFile> condition) {
        scheduleAutoPopup(editor, CompletionType.BASIC, condition);
    }

    public abstract void scheduleAutoPopup(Editor editor, CompletionType type, Condition<? super PsiFile> condition);
    public abstract void cancelAllRequests();
    public abstract void autoPopupParameterInfo(Editor editor, PsiElement highlighted);
    public abstract void waitForDelayedActions(long duration, TimeUnit unit) throws TimeoutException;
    public abstract void autoPopupMemberLookup(Editor editor, Condition<? super PsiFile> condition);
    public abstract void autoPopupMemberLookup(Editor editor, CompletionType type, Condition<? super PsiFile> condition);

    private static final class Request {
        final Editor editor;
        final CompletionType type;
        final Condition<? super PsiFile> condition;
        final CompletableFuture<Void> done = new CompletableFuture<>();
        long stamp;
        int offset;
        boolean captured;
        boolean running;

        Request(Editor editor, CompletionType type, Condition<? super PsiFile> condition) {
            this.editor = editor;
            this.type = type;
            this.condition = condition;
        }

        void captureCurrentPosition() {
            stamp = editor.getDocument().getModificationStamp();
            offset = editor.getCaretModel().getCurrentCaret().getSelectionEnd();
            captured = true;
        }

        boolean isCurrent() {
            return !editor.isDisposed() && !editor.isViewer() && editor.getDocument().isWritable()
                    && editor.getDocument().getModificationStamp() == stamp
                    && editor.getCaretModel().getCurrentCaret().getSelectionEnd() == offset;
        }
    }

    private static final class ScopedController extends AutoPopupController implements Disposable {
        private final Project project;
        private final Application owner = ApplicationManager.getApplication();
        private final ClassLoader loader = WindowPool.pluginCallerLoader();
        private final IdentityHashMap<Editor, Request> pending = new IdentityHashMap<>();
        private final Runnable disconnect;
        private volatile boolean disposed;

        private ScopedController(Project project) {
            this.project = project;
            disconnect = Disposer.registerWithDisposal(project, this::dispose);
        }

        @Override public void scheduleAutoPopup(Editor editor, CompletionType type, Condition<? super PsiFile> condition) {
            Objects.requireNonNull(editor);
            Objects.requireNonNull(type);
            ensureOwner();
            if (editor.getProject() != project) throw new IllegalArgumentException("The editor belongs to another completion project");
            if (inactive() || editor.isDisposed() || editor.isViewer()) return;
            var next = new Request(editor, type, condition);
            if (SwingUtilities.isEventDispatchThread()) next.captureCurrentPosition();
            synchronized (pending) {
                if (inactive()) return;
                var previous = pending.put(editor, next);
                if (previous != null) previous.done.complete(null);
            }
            owner.invokeLater(() -> dispatch(next));
        }

        private void afterTyping(Editor editor, boolean completed) {
            synchronized (pending) {
                var request = pending.get(editor);
                if (request == null || request.running) return;
                if (completed) request.captureCurrentPosition();
                else {
                    pending.remove(editor);
                    request.done.complete(null);
                }
            }
        }

        private void dispatch(Request request) {
            synchronized (pending) {
                if (pending.get(request.editor) != request || request.running) return;
                request.running = true;
            }
            try {
                if (!inactive() && !request.editor.isDisposed()) {
                    if (!request.captured) request.captureCurrentPosition();
                    if (request.isCurrent()) complete(request);
                }
                request.done.complete(null);
            } catch (ProcessCanceledException canceled) {
                request.done.complete(null);
            } catch (RuntimeException | Error failure) {
                request.done.completeExceptionally(failure);
                throw failure;
            } finally {
                synchronized (pending) { pending.remove(request.editor, request); }
            }
        }

        private void complete(Request request) {
            var editor = request.editor;
            if (LookupManager.getActiveLookup(editor) != null) return;
            var document = editor.getDocument();
            var manager = PsiDocumentManager.getInstance(project);
            if (!manager.isCommitted(document)) manager.commitDocument(document);
            var file = manager.getPsiFile(document);
            if (file == null || !file.isValid() || inactive() || !request.isCurrent()) return;
            var service = CompletionService.getCompletionService();
            var session = owner.runReadAction((com.intellij.openapi.util.Computable<com.intellij.codeInsight.completion.CompletionSession>) () -> {
                if (request.condition != null && !request.condition.value(file)) return null;
                return service.collectVariants(CompletionService.parametersAtCaret(editor, file, request.type, true));
            });
            synchronized (pending) {
                if (pending.get(editor) != request) return;
            }
            if (session != null && !inactive() && request.isCurrent()) LookupManager.showCompletion(editor, session);
        }

        @Override public void autoPopupMemberLookup(Editor editor, Condition<? super PsiFile> condition) {
            scheduleAutoPopup(editor, condition);
        }
        @Override public void autoPopupMemberLookup(Editor editor, CompletionType type, Condition<? super PsiFile> condition) {
            scheduleAutoPopup(editor, type, condition);
        }

        @Override public void autoPopupParameterInfo(Editor editor, PsiElement highlighted) {
            if (editor.getProject() != project) throw new IllegalArgumentException("The editor belongs to another completion project");
            throw new UnsupportedOperationException("Parameter hints require a parameter info provider");
        }

        @Override public void cancelAllRequests() {
            ensureOwner();
            cancelPending();
        }

        private void cancelPending() {
            List<Request> cancelled;
            synchronized (pending) {
                cancelled = new ArrayList<>(pending.values());
                pending.clear();
            }
            cancelled.forEach(request -> request.done.complete(null));
        }

        @Override public void waitForDelayedActions(long duration, TimeUnit unit) throws TimeoutException {
            ensureOwner();
            List<Request> queued;
            synchronized (pending) { queued = List.copyOf(pending.values()); }
            if (SwingUtilities.isEventDispatchThread()) {
                for (var entry : queued) if (!entry.done.isDone()) dispatch(entry);
                return;
            }
            var finished = CompletableFuture.allOf(queued.stream().map(request -> request.done).toArray(CompletableFuture[]::new));
            try {
                finished.get(duration, unit);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new ProcessCanceledException(interrupted);
            } catch (ExecutionException failure) {
                var cause = failure.getCause();
                if (cause instanceof RuntimeException error) throw error;
                if (cause instanceof Error error) throw error;
                throw new IllegalStateException("Scheduled completion failed", cause);
            }
        }

        private void ensureOwner() {
            if (ApplicationManager.getApplication() != owner)
                throw new IllegalStateException("The popup controller belongs to another worker");
        }

        private boolean inactive() {
            return disposed || project.isDisposed() || owner.isDisposed() || WindowPool.isWindowDisposed(loader);
        }

        @Override public void dispose() {
            if (disposed) return;
            disposed = true;
            cancelPending();
            disconnect.run();
        }
    }
}
