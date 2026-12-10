package kotlinx.coroutines;
import kotlin.coroutines.CoroutineContext;

/** Compile-only ABI, excluded from the worker archive. */
public class CoroutineName implements CoroutineContext.Element {
    public CoroutineName(String name) {}
    public native CoroutineContext.Element get(CoroutineContext.Key key);
    public native CoroutineContext plus(CoroutineContext context);
}
