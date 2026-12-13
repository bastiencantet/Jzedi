package kotlinx.coroutines;

import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;

/** Compile-only signature, excluded from the runtime bridge. */
public abstract class CoroutineDispatcher extends AbstractCoroutineContextElement
        implements kotlin.coroutines.ContinuationInterceptor {
    protected CoroutineDispatcher() { super(null); }
    public abstract boolean isDispatchNeeded(CoroutineContext context);
    public abstract void dispatch(CoroutineContext context, Runnable block);
    public void dispatchYield(CoroutineContext context, Runnable block) { dispatch(context, block); }
}
