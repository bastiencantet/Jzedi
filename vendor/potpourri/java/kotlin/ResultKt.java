package kotlin;

/** Compile-only signature implemented by the verified Kotlin standard library. */
public final class ResultKt {
    private ResultKt() {}
    public static native void throwOnFailure(Object value) throws Throwable;
}
