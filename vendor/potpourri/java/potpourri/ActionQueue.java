package potpourri;

import com.intellij.openapi.fileChooser.FileChooser;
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

    private ActionQueue(FileChooser.Host fileHost, ClassLoader loader) {
        this.fileHost = fileHost;
        this.loader = loader;
    }

    static void run(Runnable action) throws InterruptedException, ExecutionException {
        run(action, null);
    }

    static void run(Runnable action, FileChooser.Host fileHost) throws InterruptedException, ExecutionException {
        run(action, fileHost, Thread.currentThread().getContextClassLoader());
    }

    static void run(Runnable action, FileChooser.Host fileHost, ClassLoader loader)
            throws InterruptedException, ExecutionException {
        var queue = new ActionQueue(fileHost, loader);
        queue.enqueue(action);
        queue.finished.get();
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
