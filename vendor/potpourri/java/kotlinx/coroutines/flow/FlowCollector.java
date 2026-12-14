package kotlinx.coroutines.flow;

import kotlin.Unit;
import kotlin.coroutines.Continuation;

/** Compile-only Kotlin ABI. */
public interface FlowCollector<T> {
    Object emit(T value, Continuation<? super Unit> continuation);
}
