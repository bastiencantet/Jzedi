package com.intellij.platform.rpc;

import java.util.function.Function;
import kotlin.ResultKt;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import kotlin.coroutines.jvm.internal.ContinuationImpl;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowCollector;
import kotlinx.coroutines.flow.StateFlow;

/** Sequence one suspend getter and collection under the same window-owned coroutine context. */
final class LocalSuspendFlow extends ContinuationImpl {
    private final Function<Continuation<Object>, Object> open;
    private final Runnable requireLiveOwner;
    private final FlowCollector<Object> collector;
    private boolean collecting;

    @SuppressWarnings("unchecked")
    LocalSuspendFlow(Continuation<? super Unit> completion, Function<Continuation<Object>, Object> open,
                     Runnable requireLiveOwner, FlowCollector<Object> collector) {
        super((Continuation<Object>) completion);
        this.open = open;
        this.requireLiveOwner = requireLiveOwner;
        this.collector = collector;
    }

    Object start() {
        requireLiveOwner.run();
        return collectResult(open.apply(this));
    }

    @Override protected Object invokeSuspend(Object result) {
        try {
            ResultKt.throwOnFailure(result);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Local event observation failed", failure);
        }
        requireLiveOwner.run();
        return collecting ? Unit.INSTANCE : collectResult(result);
    }

    private Object collectResult(Object result) {
        if (result == IntrinsicsKt.getCOROUTINE_SUSPENDED()) return result;
        requireLiveOwner.run();
        if (!(result instanceof Flow<?> flow) || result instanceof StateFlow<?>)
            throw new IllegalStateException("Local event getter did not return an event Flow");
        collecting = true;
        return flow.collect(collector, this);
    }
}
