package com.intellij.openapi.util;

import com.intellij.util.Consumer;

/** Carries the value published with the first outcome, including a rejected outcome. */
public class AsyncResult<T> extends ActionCallback {
    protected volatile T myResult;
    @FunctionalInterface public interface Handler<T> { void run(T result); }

    public AsyncResult<T> setDone(T result) {
        finish(true, null, () -> myResult = result);
        return this;
    }

    public AsyncResult<T> setRejected(T result) {
        finish(false, null, () -> myResult = result);
        return this;
    }

    public AsyncResult<T> doWhenDone(Handler<? super T> handler) {
        doWhenDone(() -> handler.run(myResult));
        return this;
    }

    public AsyncResult<T> doWhenDone(Consumer<? super T> handler) {
        doWhenDone(() -> handler.consume(myResult));
        return this;
    }

    @Override public final AsyncResult<T> notify(ActionCallback target) {
        super.notify(target);
        return this;
    }

    public T getResult() { return myResult; }
    public T getResultSync() { return getResultSync(-1); }
    public T getResultSync(long timeout) { waitFor(timeout); return myResult; }
    public static <R> AsyncResult<R> done(R result) { return new AsyncResult<R>().setDone(result); }
}
