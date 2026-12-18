package kotlin.coroutines;
/** Compile-only Kotlin ABI. Excluded from the host JAR. */
public interface Continuation<T> {
    CoroutineContext getContext();
}
