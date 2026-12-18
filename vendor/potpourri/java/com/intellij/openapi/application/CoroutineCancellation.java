package com.intellij.openapi.application;

/** A cancellation checkpoint for Java APIs that can also run without Kotlin. */
public final class CoroutineCancellation {
    private static final ThreadLocal<Runnable> CHECK = new ThreadLocal<>();

    private record OwnedWork(Runnable check, com.intellij.openapi.util.Disposer tree) implements Runnable {
        @Override public void run() { check.run(); }
    }

    static Runnable track(Runnable check, com.intellij.openapi.util.Disposer tree) {
        return tree == null ? check : new OwnedWork(check, tree);
    }

    public static boolean owns(com.intellij.openapi.util.Disposer tree) {
        return CHECK.get() instanceof OwnedWork work && work.tree() == tree;
    }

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
