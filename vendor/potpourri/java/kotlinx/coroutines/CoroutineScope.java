package kotlinx.coroutines;
import kotlin.coroutines.CoroutineContext;

/** Compile-only ABI, excluded from the worker archive. */
public interface CoroutineScope { CoroutineContext getCoroutineContext(); }
