package com.intellij.openapi.application;

import java.util.List;
import java.util.Objects;

/** A scoped operation with deterministic completion, including cleanup failures. */
public abstract class AccessToken implements AutoCloseable {
    public static final AccessToken EMPTY_ACCESS_TOKEN = new AccessToken() {
        @Override public void finish() {}
    };

    @Override public final void close() { finish(); }
    public abstract void finish();

    public static AccessToken create(Runnable onFinish) {
        Objects.requireNonNull(onFinish);
        return new AccessToken() {
            @Override public void finish() { onFinish.run(); }
        };
    }

    public static AccessToken compound(List<AccessToken> tokens) {
        if (tokens.isEmpty()) return EMPTY_ACCESS_TOKEN;
        var snapshot = List.copyOf(tokens);
        if (snapshot.size() == 1) return snapshot.get(0);
        return create(() -> {
            Throwable failure = null;
            for (var token : snapshot) {
                try { token.finish(); }
                catch (RuntimeException | Error cause) {
                    if (failure == null) failure = cause;
                    else if (failure != cause) failure.addSuppressed(cause);
                }
            }
            if (failure instanceof RuntimeException error) throw error;
            if (failure instanceof Error error) throw error;
        });
    }
}
