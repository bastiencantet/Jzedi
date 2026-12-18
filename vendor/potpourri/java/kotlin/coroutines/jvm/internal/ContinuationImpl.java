package kotlin.coroutines.jvm.internal;

import kotlin.coroutines.Continuation;

/** Compile-only Kotlin ABI. */
public abstract class ContinuationImpl implements Continuation<Object> {
    public ContinuationImpl(Continuation<Object> completion) {}
    @Override public native kotlin.coroutines.CoroutineContext getContext();
    protected abstract Object invokeSuspend(Object result);
}
