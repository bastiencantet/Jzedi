package kotlinx.coroutines;
import kotlin.coroutines.CoroutineContext;

public interface ThreadContextElement<S> extends CoroutineContext.Element {
    S updateThreadContext(CoroutineContext context);
    void restoreThreadContext(CoroutineContext context, S oldState);
}
