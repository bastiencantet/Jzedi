package kotlinx.coroutines.flow;

import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function2;

public final class FlowKt {
    private FlowKt() {}

    public static <T> Flow<T> asFlow(Iterable<? extends T> source) { throw new UnsupportedOperationException(); }
    public static Object collect(Flow<?> flow, Function2<?, ?, ?> action, Continuation<?> continuation) {
        throw new UnsupportedOperationException();
    }
}
