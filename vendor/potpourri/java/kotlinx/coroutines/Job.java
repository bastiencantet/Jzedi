package kotlinx.coroutines;
import kotlin.coroutines.CoroutineContext;

/** Compile-only ABI, excluded from the worker archive. */
public interface Job extends CoroutineContext.Element {
    final class Key implements CoroutineContext.Key {}
    Key Key = null;
    boolean isActive();
    Object join(kotlin.coroutines.Continuation<? super kotlin.Unit> continuation);
    void cancel(java.util.concurrent.CancellationException reason);
    DisposableHandle invokeOnCompletion(kotlin.jvm.functions.Function1<Throwable, kotlin.Unit> handler);
}
