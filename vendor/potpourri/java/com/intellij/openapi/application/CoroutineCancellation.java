package com.intellij.openapi.application;

/** A cancellation checkpoint for Java APIs that can also run without Kotlin. */
public final class CoroutineCancellation {
    private static final ThreadLocal<Runnable> CHECK = new ThreadLocal<>();

    private CoroutineCancellation() {}

    static Runnable install(Runnable check) {
        Runnable previous = CHECK.get();
        if (check == null) CHECK.remove();
        else CHECK.set(check);
        return previous;
    }

    public static void checkActive() {
        Runnable check = CHECK.get();
        if (check != null) check.run();
    }
}
