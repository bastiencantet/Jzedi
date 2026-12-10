package kotlinx.coroutines.future;

/** Compile-only Kotlin ABI. */
public final class FutureKt {
    public static native <T> Object await(java.util.concurrent.CompletionStage<T> stage,
                                          kotlin.coroutines.Continuation<? super T> continuation);
}
