package kotlinx.coroutines;

/** Compile-only signature. The worker loads the verified Kotlin runtime. */
public final class Dispatchers {
    public static Dispatchers INSTANCE;
    private Dispatchers() {}
    public static native CoroutineDispatcher getIO();
    public static native CoroutineDispatcher getDefault();
}
