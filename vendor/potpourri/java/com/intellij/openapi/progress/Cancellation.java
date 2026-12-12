package com.intellij.openapi.progress;

import com.intellij.openapi.application.CoroutineCancellation;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

public final class Cancellation {
    private Cancellation() {}

    public static boolean isInNonCancelableSection() {
        return ProgressManager.getInstance().isInNonCancelableSection();
    }

    public static void checkCancelled() {
        if (isInNonCancelableSection()) return;
        ProgressManager.checkCanceled();
        try {
            CoroutineCancellation.checkActive();
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (CancellationException canceled) {
            throw new ProcessCanceledException(canceled);
        }
    }

    public static <T> T forceNonCancellableSectionInClassInitializer(Supplier<T> initializer) {
        Objects.requireNonNull(initializer);
        return ProgressManager.getInstance().computeInNonCancelableSection(initializer::get);
    }
}
