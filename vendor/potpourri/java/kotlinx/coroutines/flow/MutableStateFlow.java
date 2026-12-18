package kotlinx.coroutines.flow;

/** Compile-only Kotlin ABI. */
public interface MutableStateFlow<T> extends StateFlow<T> {
    void setValue(T value);
}
