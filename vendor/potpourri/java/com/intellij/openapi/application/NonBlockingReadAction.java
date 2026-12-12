package com.intellij.openapi.application;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.concurrency.CancellablePromise;

public interface NonBlockingReadAction<T> {
    NonBlockingReadAction<T> inSmartMode(Project project);
    NonBlockingReadAction<T> withDocumentsCommitted(Project project);
    NonBlockingReadAction<T> expireWhen(BooleanSupplier expired);
    NonBlockingReadAction<T> wrapProgress(ProgressIndicator indicator);
    NonBlockingReadAction<T> expireWith(Disposable parent);
    NonBlockingReadAction<T> finishOnUiThread(ModalityState modality, Consumer<? super T> consumer);
    NonBlockingReadAction<T> coalesceBy(Object... identity);
    CancellablePromise<T> submit(Executor executor);
    T executeSynchronously();
}
