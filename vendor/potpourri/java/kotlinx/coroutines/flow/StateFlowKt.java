package kotlinx.coroutines.flow;

/** Compile-only Kotlin ABI. */
public final class StateFlowKt {
    private StateFlowKt() {}
    public static <T> MutableStateFlow<T> MutableStateFlow(T value) {
        throw new UnsupportedOperationException("The coroutine runtime is unavailable");
    }
}
