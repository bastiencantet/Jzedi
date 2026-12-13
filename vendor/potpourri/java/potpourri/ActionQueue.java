package potpourri;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileTypes.FileType;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import javax.swing.SwingUtilities;

/** Tracks callbacks belonging to one action without changing persistent tool window dispatch. */
public final class ActionQueue {
    private static final ThreadLocal<ActionQueue> CURRENT = new ThreadLocal<>();
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private int pending;
    private int scheduled;
    private final FileChooser.Host fileHost;
    private final ClassLoader loader;
    private final String[][] bindings;
    private boolean readingFileType;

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
        queue.finished.get();
    }

    /** File associations are scoped to this action and the callbacks it queued. */
    public static FileType declaredFileType(String name) {
        ActionQueue queue = CURRENT.get();
        if (queue == null || queue.readingFileType || queue.bindings.length == 0) return null;
        queue.readingFileType = true;
        try {
            return ActionFileTypes.resolve(name, queue.bindings, queue.loader);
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

    private void enqueue(Runnable action) {
        if (++scheduled > 1025) throw new IllegalStateException("Too many deferred action callbacks");
        pending++;
        SwingUtilities.invokeLater(() -> {
            if (finished.isDone()) return;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            CURRENT.set(this);
            Throwable failure = null;
            try {
                thread.setContextClassLoader(loader);
                try (var scope = fileHost == null ? null : FileChooser.withHost(fileHost)) {
                    action.run();
                }
            } catch (Throwable error) {
                failure = error;
            } finally {
                thread.setContextClassLoader(previous);
                CURRENT.remove();
                pending--;
                if (failure != null) finished.completeExceptionally(failure);
                else if (pending == 0) finished.complete(null);
            }
        });
    }
}
