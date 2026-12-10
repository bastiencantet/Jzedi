package kotlinx.coroutines;
import kotlin.coroutines.CoroutineContext;

/** Compile-only ABI, excluded from the worker archive. */
public class CoroutineScopeKt { public static native CoroutineScope CoroutineScope(CoroutineContext context); }
