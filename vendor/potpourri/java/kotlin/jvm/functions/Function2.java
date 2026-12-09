package kotlin.jvm.functions;
/** Compile-only Kotlin ABI. Excluded from the host JAR. */
public interface Function2<A, B, T> { T invoke(A a, B b); }
