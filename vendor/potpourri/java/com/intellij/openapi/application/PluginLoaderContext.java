package com.intellij.openapi.application;

import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.ThreadContextElement;

/** Restore the window's service registry across dispatcher switches without retaining it on pooled threads. */
public final class PluginLoaderContext extends AbstractCoroutineContextElement implements ThreadContextElement<ClassLoader> {
    private static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
    private final ClassLoader loader;

    public PluginLoaderContext(ClassLoader loader) {
        super(KEY);
        this.loader = loader;
    }

    public ClassLoader updateThreadContext(CoroutineContext context) {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        return previous;
    }

    public void restoreThreadContext(CoroutineContext context, ClassLoader previous) {
        Thread.currentThread().setContextClassLoader(previous);
    }
}
