package potpourri;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import javax.swing.SwingUtilities;

/** Tracks callbacks belonging to one action without changing persistent tool window dispatch. */
public final class ActionQueue {
    private static final ThreadLocal<ActionQueue> CURRENT = new ThreadLocal<>();
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private int pending;
    private int scheduled;
    private final Map<Callback, Runnable> callbacks = new HashMap<>();
    private FileChooser.Host fileHost;
    private ClassLoader loader;
    private final String[][] bindings;
    private boolean readingFileType;
    private volatile Project readProject;
    private volatile List<Path> readRoots = List.of();

    private ActionQueue(FileChooser.Host fileHost, ClassLoader loader, String[][] bindings) {
        this.fileHost = fileHost;
        this.loader = loader;
        this.bindings = bindings;
    }

    static void run(Runnable action) throws InterruptedException, ExecutionException {
        run(action, null);
    }

    static void run(Runnable action, FileChooser.Host fileHost) throws InterruptedException, ExecutionException {
        run(action, fileHost, Thread.currentThread().getContextClassLoader());
    }

    static void run(Runnable action, FileChooser.Host fileHost, ClassLoader loader)
            throws InterruptedException, ExecutionException {
        run(action, fileHost, loader, new String[0][]);
    }

    static void run(Runnable action, FileChooser.Host fileHost, ClassLoader loader, String[][] bindings)
            throws InterruptedException, ExecutionException {
        var queue = new ActionQueue(fileHost, loader, bindings);
        queue.enqueue(action);
        try {
            queue.finished.get();
        } catch (InterruptedException interrupted) {
            queue.finish(interrupted);
            throw interrupted;
        }
    }

    static List<Path> readRoots() {
        var queue = CURRENT.get();
        return queue == null ? null : queue.readRoots;
    }

    static boolean ownsReadProject(Project project) {
        var queue = CURRENT.get();
        return project != null && queue != null && queue.readProject == project;
    }

    static void bindReadProject(Project project) {
        var queue = CURRENT.get();
        if (queue == null) throw new IllegalStateException("File access requires an active action");
        synchronized (queue) {
            if (queue.finished.isDone() || queue.readProject != null)
                throw new IllegalStateException("File access requires a new action project");
            queue.readProject = project;
        }
    }

    static void setReadRoots(List<Path> approved) {
        var queue = CURRENT.get();
        if (queue != null) queue.updateReadRoots(approved);
        else if (!approved.isEmpty()) throw new IllegalStateException("File approval requires an active action");
    }

    private synchronized void updateReadRoots(List<Path> approved) {
        if (finished.isDone() && !approved.isEmpty())
            throw new IllegalStateException("File approval requires an active action");
        readRoots = List.copyOf(approved);
    }

    /** File associations are scoped to this action and the callbacks it queued. */
    public static FileType declaredFileType(String name) {
        ActionQueue queue = CURRENT.get();
        if (queue == null || queue.readingFileType || queue.bindings.length == 0) return null;
        ClassLoader actionLoader;
        synchronized (queue) {
            if (queue.finished.isDone()) return null;
            actionLoader = queue.loader;
        }
        queue.readingFileType = true;
        try {
            return ActionFileTypes.resolve(name, queue.bindings, actionLoader);
        } catch (ReflectiveOperationException error) {
            throw new IllegalArgumentException("Invalid action file type", error);
        } finally {
            queue.readingFileType = false;
        }
    }

    public static void invokeLater(Runnable action) {
        var queue = CURRENT.get();
        if (queue == null) SwingUtilities.invokeLater(action);
        else queue.enqueue(action);
    }

    private synchronized void enqueue(Runnable action) {
        if (finished.isDone()) return;
        if (++scheduled > 1025) throw new IllegalStateException("Too many deferred action callbacks");
        pending++;
        var callback = new Callback(this);
        callbacks.put(callback, action);
        SwingUtilities.invokeLater(callback);
    }

    private void dispatch(Callback callback) {
        Runnable action;
        ClassLoader actionLoader;
        FileChooser.Host chooser;
        synchronized (this) {
            callback.owner = null;
            action = callbacks.remove(callback);
            if (action == null) return;
            actionLoader = loader;
            chooser = fileHost;
        }
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        var previousQueue = CURRENT.get();
        CURRENT.set(this);
        Throwable failure = null;
        try {
            thread.setContextClassLoader(actionLoader);
            try (var scope = chooser == null ? null : FileChooser.withHost(chooser)) {
                action.run();
            }
        } catch (Throwable error) {
            failure = error;
        } finally {
            thread.setContextClassLoader(previousLoader);
            if (previousQueue == null) CURRENT.remove();
            else CURRENT.set(previousQueue);
            synchronized (this) {
                pending--;
                if (failure != null || pending == 0) finish(failure);
            }
        }
    }

    private synchronized void finish(Throwable failure) {
        if (finished.isDone()) return;
        readRoots = List.of();
        readProject = null;
        for (var callback : callbacks.keySet()) callback.owner = null;
        callbacks.clear();
        fileHost = null;
        loader = null;
        if (failure == null) finished.complete(null);
        else finished.completeExceptionally(failure);
    }

    /** Swing may retain the posted callback until it drains the event queue. */
    private static final class Callback implements Runnable {
        private volatile ActionQueue owner;

        private Callback(ActionQueue owner) {
            this.owner = owner;
        }

        @Override public void run() {
            var queue = owner;
            if (queue != null) queue.dispatch(this);
        }
    }
}
