package kotlinx.coroutines;

/** Compile-only Kotlin ABI. */
public final class InterruptibleKt {
    public static native <T> Object runInterruptible(kotlin.coroutines.CoroutineContext context,
        kotlin.jvm.functions.Function0<? extends T> block, kotlin.coroutines.Continuation<? super T> continuation);
}
