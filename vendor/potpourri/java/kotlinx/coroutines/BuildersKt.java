package kotlinx.coroutines;

import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.jvm.functions.Function2;

/** Compile-only Kotlin ABI. */
public final class BuildersKt {
    public static native Object runBlocking(CoroutineContext context, Function2<?, ?, ?> action) throws InterruptedException;
    public static native Object withContext(CoroutineContext context, Function2<?, ?, ?> action, Continuation<?> continuation);
}
