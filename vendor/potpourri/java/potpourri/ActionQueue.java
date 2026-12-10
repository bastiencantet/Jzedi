package potpourri;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import javax.swing.SwingUtilities;

/** Tracks callbacks belonging to one action without changing persistent tool window dispatch. */
public final class ActionQueue {
    private static final ThreadLocal<ActionQueue> CURRENT = new ThreadLocal<>();
    private final CompletableFuture<Void> finished = new CompletableFuture<>();
    private int pending;
    private int scheduled;

    private ActionQueue() {}

    static void run(Runnable action) throws InterruptedException, ExecutionException {
        var queue = new ActionQueue();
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
            CURRENT.set(this);
            try {
                action.run();
            } catch (Throwable failure) {
                finished.completeExceptionally(failure);
            } finally {
                CURRENT.remove();
                if (--pending == 0) finished.complete(null);
            }
        });
    }
}
