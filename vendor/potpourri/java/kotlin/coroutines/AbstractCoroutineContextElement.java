package kotlin.coroutines;

public abstract class AbstractCoroutineContextElement implements CoroutineContext.Element {
    protected AbstractCoroutineContextElement(CoroutineContext.Key key) {}
    public native CoroutineContext.Element get(CoroutineContext.Key key);
    public native CoroutineContext plus(CoroutineContext context);
}
