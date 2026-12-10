package kotlin.coroutines;

public interface CoroutineContext {
    interface Key {}
    interface Element extends CoroutineContext {}
    Element get(Key key);
    CoroutineContext plus(CoroutineContext context);
}
