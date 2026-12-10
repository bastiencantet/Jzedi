package kotlinx.coroutines;

/** Compile-only ABI, excluded from the worker archive. */
public class SupervisorKt { public static native CompletableJob SupervisorJob(Job parent); }
