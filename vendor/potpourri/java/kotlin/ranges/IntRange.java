package kotlin.ranges;

/** Compile-only Kotlin ABI. The runtime supplies IntRange and its IntProgression base. */
public abstract class IntRange {
    public abstract boolean contains(int value);
    public abstract int getFirst();
    public abstract int getLast();
}
