package com.intellij.openapi.application;

import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.openapi.util.UserDataHolder;
import java.awt.Component;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import com.intellij.util.concurrency.AppExecutorUtil;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

public interface Application extends com.intellij.openapi.components.ComponentManagerEx, UserDataHolder {
    <T> T getService(Class<T> type);
    void runReadAction(Runnable operation);
    <T> T runReadAction(Computable<T> operation);
    <T, E extends Throwable> T runReadAction(ThrowableComputable<T, E> operation) throws E;
    void runWriteAction(Runnable operation);

    default <T> T runWriteAction(Computable<T> operation) {
        return runWriteAction((ThrowableComputable<T, RuntimeException>) operation::compute);
    }

    @SuppressWarnings("unchecked")
    default <T, E extends Throwable> T runWriteAction(ThrowableComputable<T, E> operation) throws E {
        Objects.requireNonNull(operation);
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        runWriteAction(() -> {
            try {
                result.set(operation.compute());
            } catch (Throwable thrown) {
                failure.set(thrown);
            }
        });
        if (failure.get() != null) throw (E) failure.get();
        return result.get();
    }
    <T, E extends Throwable> T runWriteIntentReadAction(
            com.intellij.openapi.util.ThrowableComputable<T, E> operation) throws E;
    boolean isReadAccessAllowed();
    boolean isWriteAccessAllowed();
    boolean isDisposed();
    default boolean isInternal() { return Boolean.getBoolean("potpourri.host.internal"); }
    default boolean isEAP() { return Boolean.getBoolean("potpourri.host.eap"); }
    default <T> T getComponent(Class<T> type) { return getService(type); }

    default void assertReadAccessAllowed() {
        if (!isReadAccessAllowed()) throw new IllegalStateException("Application read access is required");
    }

    default void assertReadAccessNotAllowed() {
        if (isReadAccessAllowed()) throw new IllegalStateException("Application read access must not be held");
    }

    default void assertWriteAccessAllowed() {
        if (!isWriteAccessAllowed()) throw new IllegalStateException("Application write access is required");
    }

    default void assertIsNonDispatchThread() {
        if (isDispatchThread()) throw new IllegalStateException("Expected a background thread");
    }

    /** The listener is removed with its parent. */
    void addApplicationListener(ApplicationListener listener, com.intellij.openapi.Disposable parent);

    default boolean isCommandLine() { return false; }
    boolean holdsReadLock();
    boolean isWriteIntentLockAcquired();

    default void assertWriteIntentLockAcquired() {
        if (!isWriteIntentLockAcquired()) throw new IllegalStateException("Application write intent is required");
    }

    default ModalityState getCurrentModalityState() { return ModalityState.current(); }
    default ModalityState getModalityStateForComponent(Component component) { return ModalityState.stateForComponent(component); }
    default ModalityState getDefaultModalityState() { return ModalityState.defaultModalityState(); }
    default ModalityState getNoneModalityState() { return ModalityState.nonModal(); }
    default ModalityState getAnyModalityState() { return ModalityState.any(); }

    void saveSettings();

    default void saveAll() {
        com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().saveAllDocuments();
        saveSettings();
    }

    default boolean isHeadlessEnvironment() { return java.awt.GraphicsEnvironment.isHeadless(); }
    default boolean isUnitTestMode() { return false; }
    default boolean isDispatchThread() { return javax.swing.SwingUtilities.isEventDispatchThread(); }
    default void assertIsDispatchThread() {
        if (!isDispatchThread()) throw new IllegalStateException("Expected the Swing event dispatch thread");
    }

    default void invokeLater(Runnable action) { invokeLater(action, getDefaultModalityState()); }

    default void invokeLater(Runnable action, Condition<?> expired) {
        invokeLater(action, getDefaultModalityState(), expired);
    }

    default void invokeLater(Runnable action, ModalityState state) {
        invokeLater(action, state, Condition.FALSE);
    }

    default void invokeLater(Runnable action, ModalityState state, Condition<?> expired) {
        Objects.requireNonNull(action);
        Objects.requireNonNull(state);
        Objects.requireNonNull(expired);
        com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(() -> {
            if (!isDisposed() && !expired.value(null) && !isDisposed()) action.run();
        });
    }

    default void invokeLaterOnWriteThread(Runnable action) {
        invokeLaterOnWriteThread(action, getDefaultModalityState());
    }

    default void invokeLaterOnWriteThread(Runnable action, ModalityState state) {
        invokeLaterOnWriteThread(action, state, Condition.FALSE);
    }

    default void invokeLaterOnWriteThread(Runnable action, ModalityState state, Condition<?> expired) {
        Objects.requireNonNull(action);
        invokeLater(() -> runWriteIntentReadAction(() -> {
            action.run();
            return null;
        }), state, expired);
    }

    default void invokeAndWait(Runnable action) { invokeAndWait(action, getDefaultModalityState()); }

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
