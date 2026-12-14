package kotlinx.coroutines;

import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.jvm.functions.Function2;

/** Compile-only ABI, excluded from the worker archive. */
public class CoroutineScopeKt {
    public static native CoroutineScope CoroutineScope(CoroutineContext context);
    public static native <R> Object coroutineScope(
            Function2<? super CoroutineScope, ? super Continuation<? super R>, ?> block,
            Continuation<? super R> completion);
}
