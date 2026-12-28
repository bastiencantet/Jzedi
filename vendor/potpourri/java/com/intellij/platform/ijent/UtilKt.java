package com.intellij.platform.ijent;

import kotlin.coroutines.Continuation;
import kotlin.coroutines.ContinuationInterceptor;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.Dispatchers;

/** Reads the dispatcher of the calling coroutine. Local execution needs nothing else from this module. */
public final class UtilKt {
    private UtilKt() {}

    public static Object currentCoroutineDispatcher(Continuation<? super CoroutineDispatcher> caller) {
        return dispatcher(caller.getContext());
    }

    public static Object currentCoroutineDispatchingContext(Continuation<? super CoroutineContext> caller) {
        return dispatcher(caller.getContext());
    }

    private static CoroutineDispatcher dispatcher(CoroutineContext context) {
        return context.get(ContinuationInterceptor.Key) instanceof CoroutineDispatcher current
                ? current : Dispatchers.getDefault();
    }
}
