package com.intellij.openapi.application;

import com.intellij.util.concurrency.EdtExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import kotlin.jvm.functions.Function0;

public final class ActionsKt {
    private ActionsKt() {}

    public static <T> T runReadAction(Function0<? extends T> action) {
        var result = new AtomicReference<T>();
        ApplicationManager.getApplication().runReadAction(() -> result.set(action.invoke()));
        return result.get();
    }

    public static <T> T runReadActionBlocking(Function0<? extends T> action) {
        return runReadAction(action);
    }

    public static <T> T runWriteAction(Function0<? extends T> action) {
        var result = new AtomicReference<T>();
        ApplicationManager.getApplication().runWriteAction(() -> result.set(action.invoke()));
        return result.get();
    }

    public static void invokeLater(ModalityState modality, Function0<?> action) {
        var caller = potpourri.WindowPool.pluginCallerLoader();
        var application = ApplicationManager.applicationForDeferredCallback(caller);
        if (application == null) return;
        application.invokeLater(() -> {
            if (!potpourri.WindowPool.isWindowDisposed(caller)) action.invoke();
        }, modality == null ? ModalityState.defaultModalityState() : modality);
    }

    public static void invokeLater$default(ModalityState modality, Function0<?> action, int mask, Object marker) {
        invokeLater((mask & 1) == 0 ? modality : ModalityState.defaultModalityState(), action);
    }

    public static void runInEdt(ModalityState modality, Function0<?> action) {
        if (SwingUtilities.isEventDispatchThread()) action.invoke();
        else invokeLater(modality, action);
    }

    public static void runInEdt$default(ModalityState modality, Function0<?> action, int mask, Object marker) {
        runInEdt((mask & 1) == 0 ? modality : ModalityState.defaultModalityState(), action);
    }

    public static <T> T invokeAndWaitIfNeeded(ModalityState modality, Function0<? extends T> action) {
        if (SwingUtilities.isEventDispatchThread()) return action.invoke();
        var result = new FutureTask<T>(action::invoke);
        EdtExecutorService.getInstance().execute(result);
        try {
            return result.get();
        } catch (InterruptedException interrupted) {
            result.cancel(false);
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("Interrupted waiting for the EDT");
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failed.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failed.getCause());
        }
    }

    public static <T> T invokeAndWaitIfNeeded$default(ModalityState modality, Function0<? extends T> action,
                                                     int mask, Object marker) {
        return invokeAndWaitIfNeeded((mask & 1) == 0 ? modality : ModalityState.defaultModalityState(), action);
    }
}
