package kotlinx.coroutines;

/** Compile-only signature. The worker loads the verified Kotlin runtime. */
public final class Dispatchers {
    private Dispatchers() {}
    public static native CoroutineDispatcher getIO();
}
