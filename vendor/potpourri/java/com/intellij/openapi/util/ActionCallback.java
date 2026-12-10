package com.intellij.openapi.util;

import java.util.concurrent.CompletableFuture;

public final class ActionCallback {
    public static final ActionCallback DONE = new ActionCallback(true);
    public static final ActionCallback REJECTED = new ActionCallback(false);

    private final CompletableFuture<Boolean> result = new CompletableFuture<>();

    public ActionCallback() {}
    private ActionCallback(boolean done) { result.complete(done); }

    public void setDone() { result.complete(true); }
    public void setRejected() { result.complete(false); }
    public boolean isDone() { return Boolean.TRUE.equals(result.getNow(null)); }
    public boolean isRejected() { return Boolean.FALSE.equals(result.getNow(null)); }

    public ActionCallback doWhenDone(Runnable action) {
        result.thenAccept(done -> { if (done) action.run(); });
        return this;
    }

    public ActionCallback doWhenRejected(Runnable action) {
        result.thenAccept(done -> { if (!done) action.run(); });
        return this;
    }
}
