package com.intellij.openapi.application;

import com.intellij.openapi.util.Ref;
import com.intellij.util.ThrowableRunnable;
import java.util.Objects;

public abstract class WriteAction<T> {
    @SuppressWarnings("unchecked")
    public static <E extends Throwable> void run(ThrowableRunnable<E> operation) throws E {
        Objects.requireNonNull(operation);
        var failure = new Ref<Throwable>();
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        application.runWriteAction(() -> {
            try {
                operation.run();
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        if (!failure.isNull()) throw (E)failure.get();
    }
}
