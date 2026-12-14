package com.intellij.openapi.application;

import com.intellij.openapi.util.Computable;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

public interface Application extends com.intellij.openapi.components.ComponentManagerEx {
    <T> T getService(Class<T> type);
    void runReadAction(Runnable operation);
    <T> T runReadAction(Computable<T> operation);
    void runWriteAction(Runnable operation);
    <T, E extends Throwable> T runWriteIntentReadAction(
            com.intellij.openapi.util.ThrowableComputable<T, E> operation) throws E;
    boolean isReadAccessAllowed();
    boolean isWriteAccessAllowed();
    boolean isDisposed();
    default boolean isHeadlessEnvironment() { return java.awt.GraphicsEnvironment.isHeadless(); }
    default boolean isUnitTestMode() { return false; }
    default boolean isDispatchThread() { return javax.swing.SwingUtilities.isEventDispatchThread(); }
    default void assertIsDispatchThread() {
        if (!isDispatchThread()) throw new IllegalStateException("Expected the Swing event dispatch thread");
    }

    default void invokeLater(Runnable action) {
        com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(() -> {
            if (!isDisposed()) action.run();
        });
    }

    default void invokeLater(Runnable action, ModalityState state) { invokeLater(action); }

    default void invokeAndWait(Runnable action, ModalityState state) {
        java.util.Objects.requireNonNull(action);
        if (!isDispatchThread() && (isReadAccessAllowed() || isWriteAccessAllowed()))
            throw new IllegalStateException("Cannot wait for the EDT while holding application access");
        ActionsKt.invokeAndWaitIfNeeded(state, () -> {
            if (isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
            action.run();
            return null;
        });
    }

    default Future<?> executeOnPooledThread(Runnable action) {
        return executeOnPooledThread(() -> {
            action.run();
            return null;
        });
    }

    default <T> Future<T> executeOnPooledThread(Callable<T> action) {
        var loader = potpourri.WindowPool.pluginCallerLoader();
        return AppExecutorUtil.getAppExecutorService(this).submit(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                if (isDisposed()) throw new CancellationException();
                return action.call();
            } catch (LinkageError failure) {
                com.intellij.openapi.diagnostic.Logger.getInstance(Application.class).error(failure);
                throw failure;
            } finally {
                thread.setContextClassLoader(previous);
            }
        });
    }
}
