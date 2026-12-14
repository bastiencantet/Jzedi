package potpourri;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Bounded action presentation work while the EDT continues dispatching events. */
public final class ServiceActionUpdates {
    private static final long BACKGROUND_BUDGET = TimeUnit.SECONDS.toNanos(2);
    private final BooleanSupplier current;
    private final BiFunction<AnAction, DataContext, AnActionEvent> events;
    private final ClassLoader loader = Thread.currentThread().getContextClassLoader();
    private long backgroundDeadline;

    ServiceActionUpdates(BooleanSupplier current) {
        this(current, (action, data) -> AnActionEvent.forContextMenu(action, ActionPlaces.SERVICES_POPUP, data));
    }

    public ServiceActionUpdates(BooleanSupplier current, BiFunction<AnAction, DataContext, AnActionEvent> events) {
        this.current = current;
        this.events = events;
    }

    public void requireCurrent() {
        if (!current.getAsBoolean()) throw new CancellationException();
    }

    public AnActionEvent update(AnAction action, DataContext data) {
        requireCurrent();
        var event = event(action, data);
        run(action, () -> {
            action.update(event);
            return null;
        });
        return event;
    }

    private AnActionEvent event(AnAction action, DataContext data) {
        var context = action.getActionUpdateThread() == ActionUpdateThread.BGT
                ? (DataContext) key -> readOnEdt(data, key) : data;
        return events.apply(action, context);
    }

    public AnAction[] children(ActionGroup group, AnActionEvent event) {
        return run(group, () -> group.getChildren(event));
    }

    private <T> T run(AnAction action, Supplier<T> operation) {
        requireCurrent();
        if (action.getActionUpdateThread() != ActionUpdateThread.BGT) {
            var result = operation.get();
            requireCurrent();
            return result;
        }
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Expected a Services EDT request");
        if (backgroundDeadline == 0) backgroundDeadline = System.nanoTime() + BACKGROUND_BUDGET;
        if (backgroundDeadline - System.nanoTime() <= 0) throw new CancellationException();

        var application = ApplicationManager.getApplication();
        var loop = WindowHost.createModalLoop();
        var task = new FutureTask<T>(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                if (application.isDisposed()) throw new CancellationException();
                return operation.get();
            } finally {
                thread.setContextClassLoader(previous);
            }
        }) {
            @Override protected void done() { SwingUtilities.invokeLater(loop::exit); }
        };
        var retirement = new Timer(25, ignored -> {
            if (!current.getAsBoolean() || backgroundDeadline - System.nanoTime() <= 0) task.cancel(true);
        });
        try {
            AppExecutorUtil.getAppExecutorService(application).execute(task);
            if (!task.isDone()) {
                retirement.start();
                if (!WindowHost.enterActionUpdateLoop(loop) && !task.isDone()) throw new CancellationException();
            }
            requireCurrent();
            if (!task.isDone() || backgroundDeadline - System.nanoTime() <= 0) throw new CancellationException();
            return task.get();
        } catch (RejectedExecutionException rejected) {
            throw new CancellationException();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (ExecutionException failed) {
            throw propagate(failed);
        } finally {
            retirement.stop();
            if (!task.isDone()) task.cancel(true);
        }
    }

    private Object readOnEdt(DataContext data, String key) {
        if (SwingUtilities.isEventDispatchThread()) {
            requireCurrent();
            return data.getData(key);
        }
        // SelectionPanel snapshot providers and their lazy values are EDT-owned.
        var read = new FutureTask<>(() -> {
            requireCurrent();
            if (backgroundDeadline - System.nanoTime() <= 0) throw new CancellationException();
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                return data.getData(key);
            } finally {
                thread.setContextClassLoader(previous);
            }
        });
        SwingUtilities.invokeLater(read);
        try {
            long remaining = backgroundDeadline - System.nanoTime();
            if (remaining <= 0) throw new CancellationException();
            return read.get(remaining, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (TimeoutException timeout) {
            throw new CancellationException();
        } catch (ExecutionException failed) {
            throw propagate(failed);
        } finally {
            if (!read.isDone()) read.cancel(false);
        }
    }

    private static RuntimeException propagate(ExecutionException failed) {
        var cause = failed.getCause();
        if (cause instanceof RuntimeException exception) return exception;
        if (cause instanceof Error error) throw error;
        return new IllegalStateException(cause);
    }
}
