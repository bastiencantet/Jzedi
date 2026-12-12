package kotlinx.coroutines;

/** Compile-only ABI, excluded from the worker archive. */
public interface CompletableJob extends Job {
    boolean complete();
}
