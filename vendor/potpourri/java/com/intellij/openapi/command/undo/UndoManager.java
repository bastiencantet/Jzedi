package com.intellij.openapi.command.undo;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.command.UndoConfirmationPolicy;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public abstract class UndoManager {
    public static final Key<Document> ORIGINAL_DOCUMENT = Key.create("ORIGINAL_DOCUMENT");
    private static final ThreadLocal<Boolean> REPLAY = new ThreadLocal<>();

    public static UndoManager getInstance(Project project) {
        return project == null ? getGlobalInstance() : project.getService(History.class);
    }

    public static UndoManager getGlobalInstance() {
        return ApplicationManager.getApplication().getService(GlobalHistory.class);
    }

    public abstract void undoableActionPerformed(UndoableAction action);
    public abstract void nonundoableActionPerformed(DocumentReference reference, boolean global);
    public abstract boolean isUndoInProgress();
    public abstract boolean isRedoInProgress();
    public boolean isUndoOrRedoInProgress() { return isUndoInProgress() || isRedoInProgress(); }
    public abstract void undo(FileEditor editor);
    public abstract void redo(FileEditor editor);
    public abstract boolean isUndoAvailable(FileEditor editor);
    public abstract boolean isRedoAvailable(FileEditor editor);
    public abstract Pair<String, String> getUndoActionNameAndDescription(FileEditor editor);
    public abstract Pair<String, String> getRedoActionNameAndDescription(FileEditor editor);
    public abstract long getNextUndoNanoTime(FileEditor editor);
    public abstract long getNextRedoNanoTime(FileEditor editor);
    public abstract boolean isNextUndoAskConfirmation(FileEditor editor);
    public abstract boolean isNextRedoAskConfirmation(FileEditor editor);

    /** Called after the outer command, including edits that completed before its operation threw. */
    public static void publishCommand(Project project, String name, CommandProcessor.Options options,
            List<UndoableAction> actions, boolean overflow) {
        if (actions.isEmpty() && !overflow) return;
        var app = ApplicationManager.getApplication();
        if (app.isDisposed() || project != null && project.isDisposed()) return;
        var history = (History) getInstance(project);
        if (overflow) history.clear();
        else history.install(name, options.globalUndo(), options.confirmation(), actions);
    }

    private static final com.intellij.openapi.util.Key<Boolean> CLOSED_EDITOR =
            com.intellij.openapi.util.Key.create("bridge.undo.closedEditor");

    public static void detachedEditorClosed(Project project, FileEditor editor, Document document) {
        editor.putUserData(CLOSED_EDITOR, Boolean.TRUE);
        if (document != null) getInstance(project).nonundoableActionPerformed(
                DocumentReferenceManager.getInstance().create(document), false);
    }

    public static long retainedUnits(UndoableAction action) {
        return action instanceof TextEdit edit ? edit.before.length() + (long) edit.after.length() : 1;
    }

    /** Captures the pre-edit stamp and registers the delta only after the actual edit succeeds. */
    public static Runnable documentEdit(Application owner, Document document, int offset, String before, String after) {
        var commands = CommandProcessor.getInstance();
        if (!commands.isCommandInProgress() || Boolean.TRUE.equals(REPLAY.get())
                || owner.isDisposed() || owner != ApplicationManager.getApplication()
                || before.equals(after) || UndoUtil.isUndoDisabled(document)) return () -> {};
        var edit = new TextEdit(document, offset, before, after);
        Project project = commands.getCurrentCommandProject();
        return () -> getInstance(project).undoableActionPerformed(edit);
    }

    private static final class TextEdit extends BasicUndoableAction {
        final Document document;
        final int offset;
        final String before, after;
        final long oldStamp;

        TextEdit(Document document, int offset, String before, String after) {
            super(document);
            this.document = document;
            this.offset = offset;
            this.before = before;
            this.after = after;
            oldStamp = document.getModificationStamp();
        }

        @Override public void undo() throws UnexpectedUndoException { replace(after, before); }
        @Override public void redo() throws UnexpectedUndoException { replace(before, after); }

        private void replace(String expected, String replacement) throws UnexpectedUndoException {
            int end = offset + expected.length();
            if (!document.isWritable() || end > document.getTextLength()
                    || !expected.equals(document.getText(new com.intellij.openapi.util.TextRange(offset, end)))) {
                throw new UnexpectedUndoException("The undo range no longer matches the document");
            }
            document.replaceString(offset, end, replacement);
        }
    }

    private static final class Scope {
        final Set<Document> documents = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<VirtualFile> files = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean global;
        boolean all;

        void add(DocumentReference reference) {
            var document = reference.getDocument();
            if (document != null) documents.add(document);
            else if (reference.getFile() != null) files.add(reference.getFile());
        }

        boolean includes(Document document, VirtualFile file) {
            return all || document != null && documents.contains(document) || file != null && files.contains(file);
        }

        boolean overlaps(Scope other) {
            if (all || other.all || documents.stream().anyMatch(other.documents::contains)
                    || files.stream().anyMatch(other.files::contains)) return true;
            if (files.isEmpty() && other.files.isEmpty()) return false;
            var manager = FileDocumentManager.getInstance();
            return documents.stream().map(manager::getFile).anyMatch(other.files::contains)
                    || other.documents.stream().map(manager::getFile).anyMatch(files::contains);
        }
    }

    private record Frame(String name, long time, UndoConfirmationPolicy confirmation,
                         Scope scope, List<UndoableAction> actions) {
        boolean matches(FileEditor editor) {
            if (editor == null) return scope.global;
            if (!editor.isValid() || Boolean.TRUE.equals(editor.getUserData(CLOSED_EDITOR))) return false;
            var file = editor.getFile();
            var document = editor instanceof TextEditor text ? text.getEditor().getDocument()
                    : FileDocumentManager.getInstance().getCachedDocument(file);
            return scope.includes(document, file);
        }

        boolean asksConfirmation() { return confirmation == UndoConfirmationPolicy.REQUEST_CONFIRMATION; }
    }

    private static class History extends UndoManager {
        private static final int MAX_FRAMES = 64;
        private static final long MAX_RETAINED_UNITS = 4L << 20;
        private final Project project;
        private final Application owner = ApplicationManager.getApplication();
        private final List<Frame> undo = new ArrayList<>(), redo = new ArrayList<>();
        private final Map<Document, Long> stamps = new IdentityHashMap<>();
        private boolean undoing, redoing;

        private History(Project project) { this.project = project; }

        @Override public void undoableActionPerformed(UndoableAction action) {
            Objects.requireNonNull(action);
            if (Boolean.TRUE.equals(REPLAY.get()) || owner.isDisposed() || project != null && project.isDisposed()) return;
            action.setPerformedNanoTime(System.nanoTime());
            if (!CommandProcessor.getInstance().appendUndoAction(project, action)) {
                install(null, false, UndoConfirmationPolicy.DEFAULT, List.of(action));
            }
        }

        @Override public synchronized void nonundoableActionPerformed(DocumentReference reference, boolean global) {
            if (Boolean.TRUE.equals(REPLAY.get())) return;
            var scope = new Scope();
            scope.all = global;
            if (reference != null) scope.add(reference);
            discard(scope);
            pruneStamps();
        }

        synchronized void clear() {
            undo.clear();
            redo.clear();
            stamps.clear();
        }

        synchronized void install(String name, boolean global, UndoConfirmationPolicy confirmation,
                List<UndoableAction> actions) {
            var scope = new Scope();
            scope.global = global;
            var starting = new IdentityHashMap<Document, Long>();
            for (var action : actions) {
                scope.global |= action.isGlobal();
                var references = action.getAffectedDocuments();
                if (references == null) scope.all = true;
                else for (var reference : references) scope.add(reference);
                if (action instanceof TextEdit edit) starting.putIfAbsent(edit.document, edit.oldStamp);
            }
            if (scope.global && scope.documents.isEmpty() && scope.files.isEmpty()) scope.all = true;
            scope.global |= scope.all;
            if (!scope.global && scope.documents.isEmpty() && scope.files.isEmpty()) return;
            for (var document : scope.documents) {
                long after = document.getModificationStamp();
                long first = starting.getOrDefault(document, after);
                var known = stamps.get(document);
                if (known != null && known != first) {
                    var changed = new Scope();
                    changed.documents.add(document);
                    discard(changed);
                }
                stamps.put(document, after);
            }
            redo.removeIf(frame -> frame.scope.overlaps(scope));
            long retained = cost(actions) + undo.stream().mapToLong(frame -> cost(frame.actions)).sum()
                    + redo.stream().mapToLong(frame -> cost(frame.actions)).sum();
            while (undo.size() + redo.size() >= MAX_FRAMES || retained > MAX_RETAINED_UNITS) {
                var oldest = redo.isEmpty() || !undo.isEmpty() && undo.get(0).time < redo.get(0).time ? undo : redo;
                retained -= cost(oldest.remove(0).actions);
            }
            undo.add(new Frame(name, System.nanoTime(), confirmation, scope, List.copyOf(actions)));
            pruneStamps();
        }

        private static long cost(List<UndoableAction> actions) {
            return actions.stream().mapToLong(UndoManager::retainedUnits).sum();
        }

        private void discard(Scope scope) {
            undo.removeIf(frame -> frame.scope.overlaps(scope));
            redo.removeIf(frame -> frame.scope.overlaps(scope));
        }

        private void pruneStamps() {
            stamps.keySet().removeIf(doc -> undo.stream().noneMatch(frame -> frame.scope.documents.contains(doc))
                    && redo.stream().noneMatch(frame -> frame.scope.documents.contains(doc)));
        }

        private Frame next(List<Frame> stack, FileEditor editor) {
            if (owner.isDisposed() || project != null && project.isDisposed()) return null;
            for (int i = stack.size() - 1; i >= 0; i--) {
                var frame = stack.get(i);
                if (!frame.matches(editor)) continue;
                if (frame.scope.documents.stream().anyMatch(doc -> !Objects.equals(stamps.get(doc), doc.getModificationStamp())))
                    return null;
                for (int newer = i + 1; newer < stack.size(); newer++) {
                    if (frame.scope.overlaps(stack.get(newer).scope)) return null;
                }
                return frame;
            }
            return null;
        }

        @Override public synchronized boolean isUndoAvailable(FileEditor editor) { return next(undo, editor) != null; }
        @Override public synchronized boolean isRedoAvailable(FileEditor editor) { return next(redo, editor) != null; }
        @Override public synchronized boolean isUndoInProgress() { return undoing; }
        @Override public synchronized boolean isRedoInProgress() { return redoing; }
        @Override public void undo(FileEditor editor) { replay(editor, false); }
        @Override public void redo(FileEditor editor) { replay(editor, true); }

        private void replay(FileEditor editor, boolean forward) {
            owner.assertIsDispatchThread();
            if (Boolean.TRUE.equals(REPLAY.get()) || CommandProcessor.getInstance().isCommandInProgress()) {
                throw new IllegalStateException("Cannot replay the undo history inside a command");
            }
            owner.runWriteAction(() -> transfer(editor, forward));
        }

        private synchronized void transfer(FileEditor editor, boolean forward) {
            var source = forward ? redo : undo;
            var target = forward ? undo : redo;
            var frame = next(source, editor);
            if (frame == null) return;
            if (frame.asksConfirmation()) throw new UnsupportedOperationException("The undo command requires confirmation");

            var revisions = beforeReplay(frame.scope);
            undoing = !forward;
            redoing = forward;
            REPLAY.set(true);
            try {
                var failure = applyFrame(frame, source, target, forward);
                try {
                    publishChangedPsi(revisions);
                } catch (RuntimeException | LinkageError refreshFailure) {
                    if (failure == null) throw refreshFailure;
                    failure.addSuppressed(refreshFailure);
                }
                if (failure != null) throw failure;
            } finally {
                undoing = redoing = false;
                REPLAY.remove();
            }
        }

        private Map<Document, Long> beforeReplay(Scope scope) {
            var revisions = new IdentityHashMap<Document, Long>();
            if (project == null) return revisions;
            for (var document : scope.documents) revisions.put(document, document.getModificationStamp());
            var documents = FileDocumentManager.getInstance();
            for (var file : scope.files) {
                var document = documents.getCachedDocument(file);
                if (document != null) revisions.putIfAbsent(document, document.getModificationStamp());
            }
            return revisions;
        }

        private IllegalStateException applyFrame(Frame frame, List<Frame> source, List<Frame> target, boolean forward) {
            var order = new ArrayList<>(frame.actions);
            if (!forward) Collections.reverse(order);
            int applied = 0;
            try {
                for (var action : order) {
                    run(action, forward);
                    applied++;
                }
            } catch (UnexpectedUndoException | RuntimeException | LinkageError failure) {
                for (int i = applied - 1; i >= 0; i--) {
                    try { run(order.get(i), !forward); }
                    catch (UnexpectedUndoException | RuntimeException | LinkageError rollback) {
                        if (rollback != failure) failure.addSuppressed(rollback);
                    }
                }
                discard(frame.scope);
                pruneStamps();
                return new IllegalStateException("Could not replay the undo command", failure);
            }
            source.remove(frame);
            target.add(frame);
            for (var doc : frame.scope.documents) stamps.put(doc, doc.getModificationStamp());
            return null;
        }

        private void publishChangedPsi(Map<Document, Long> revisions) {
            if (revisions.isEmpty() || project.isDisposed()) return;
            var psi = PsiDocumentManager.getInstance(project);
            IllegalStateException failure = null;
            // Publish the resulting revisions once, including a revision restored by compensation.
            // Keep unrelated dirty documents out of the replay and its notifications.
            for (var document : psi.getUncommittedDocuments()) {
                var before = revisions.get(document);
                if (before == null || before == document.getModificationStamp()) continue;
                try {
                    psi.commitDocument(document);
                } catch (RuntimeException | LinkageError error) {
                    if (failure == null) failure = new IllegalStateException("Could not publish PSI after undo or redo");
                    failure.addSuppressed(error);
                }
            }
            if (failure != null) throw failure;
        }

        private static void run(UndoableAction action, boolean forward) throws UnexpectedUndoException {
            if (forward) action.redo();
            else action.undo();
        }

        @Override public synchronized Pair<String, String> getUndoActionNameAndDescription(FileEditor editor) {
            return name(next(undo, editor), "Undo");
        }
        @Override public synchronized Pair<String, String> getRedoActionNameAndDescription(FileEditor editor) {
            return name(next(redo, editor), "Redo");
        }
        @Override public synchronized long getNextUndoNanoTime(FileEditor editor) { return time(next(undo, editor)); }
        @Override public synchronized long getNextRedoNanoTime(FileEditor editor) { return time(next(redo, editor)); }
        @Override public synchronized boolean isNextUndoAskConfirmation(FileEditor editor) { return confirms(next(undo, editor)); }
        @Override public synchronized boolean isNextRedoAskConfirmation(FileEditor editor) { return confirms(next(redo, editor)); }

        private static Pair<String, String> name(Frame frame, String verb) {
            String title = frame == null || frame.name == null || frame.name.isBlank() ? verb : verb + " " + frame.name;
            return Pair.create(title, title);
        }
        private static long time(Frame frame) { return frame == null ? -1 : frame.time; }
        private static boolean confirms(Frame frame) { return frame != null && frame.asksConfirmation(); }
    }

    private static final class GlobalHistory extends History {
        private GlobalHistory() { super(null); }
    }
}
