package kotlinx.coroutines.flow;

import kotlin.Unit;
import kotlin.coroutines.Continuation;

/** Compile-only Kotlin ABI. */
public interface Flow<T> {
    Object collect(FlowCollector<? super T> collector, Continuation<? super Unit> continuation);
}
