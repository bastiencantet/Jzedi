package kotlinx.coroutines.flow;

public interface StateFlow<T> extends SharedFlow<T> {
    T getValue();
}
