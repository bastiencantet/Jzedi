package kotlin.coroutines;

/** Compile-only signature. The worker uses the verified standard library. */
public interface ContinuationInterceptor extends CoroutineContext.Element {
    final class Key implements CoroutineContext.Key {}
    Key Key = null;
}
