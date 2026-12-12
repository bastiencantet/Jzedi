package kotlinx.coroutines;

/** Compile-only ABI, excluded from the worker archive. */
public class JobKt {
    public static native CompletableJob Job(Job parent);
    public static native void ensureActive(Job job);
}
