package kotlin.sequences;

import java.util.Iterator;

/** Compile-only Kotlin signature. */
public interface Sequence<T> {
    Iterator<T> iterator();
}
