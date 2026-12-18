package com.intellij.codeWithMe;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.AccessToken;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Function;
import kotlin.coroutines.CoroutineContext;
import kotlin.jvm.functions.Function0;

/** Plugin-local identity metadata. Client IDs never grant host permissions. */
public final class ClientId {
    public static final Companion Companion = new Companion();
    private static final ClientId HOST = new ClientId("Host");
    private final String value;

    public ClientId(String value) { this.value = Objects.requireNonNull(value); }
    public String getValue() { return value; }
    public String component1() { return value; }
    public ClientId copy(String value) { return new ClientId(value); }
    public static ClientId copy$default(ClientId self, String value, int mask, Object marker) {
        return self.copy((mask & 1) != 0 ? self.value : value);
    }
    @Override public String toString() { return "ClientId(value=" + value + ")"; }
    @Override public int hashCode() { return value.hashCode(); }
    @Override public boolean equals(Object other) { return other instanceof ClientId id && value.equals(id.value); }

    private static final class Entry {
        final ClientId id;
        Entry(ClientId id) { this.id = id; }
    }

    private static final class Session {
        final ThreadLocal<ArrayDeque<Entry>> frames = new ThreadLocal<>();
        final ArrayDeque<Entry> owners = new ArrayDeque<>();
        final HashMap<ClientId, Integer> aliases = new HashMap<>();
        volatile ClientId local = HOST;

        synchronized ClientId owner() { return owners.isEmpty() ? HOST : owners.peek().id; }
        synchronized boolean aliased(ClientId id) { return aliases.containsKey(id); }
        synchronized void overrideOwner(ClientId id, Disposable parent) {
            var entry = new Entry(Objects.requireNonNull(id));
            owners.push(entry);
            try {
                Disposer.register(parent, () -> {
                    synchronized (this) { owners.remove(entry); }
                });
            } catch (RuntimeException | Error failure) {
                owners.remove(entry);
                throw failure;
            }
        }
        synchronized void alias(ClientId id, Disposable parent) {
            Objects.requireNonNull(id);
            aliases.merge(id, 1, Integer::sum);
            try { Disposer.register(parent, () -> unalias(id)); }
            catch (RuntimeException | Error failure) {
                unalias(id);
                throw failure;
            }
        }
        synchronized void unalias(ClientId id) {
            aliases.computeIfPresent(id, (key, count) -> count == 1 ? null : count - 1);
        }

        ClientId current() {
            var stack = frames.get();
            return stack == null ? null : stack.peek().id;
        }

        AccessToken enter(ClientId id) {
            var stack = frames.get();
            if (stack == null) {
                stack = new ArrayDeque<>();
                frames.set(stack);
            }
            var frame = new Entry(id);
            stack.push(frame);
            var thread = Thread.currentThread();
            return AccessToken.create(() -> {
                if (Thread.currentThread() != thread)
                    throw new IllegalStateException("Client identity must be released on its owning thread");
                var current = frames.get();
                if (current != null && current.remove(frame) && current.isEmpty()) frames.remove();
            });
        }
    }

    private static Session session() { return ApplicationManager.getApplication().getService(Session.class); }
    public static ClientId getLocalId() { return session().local; }
    public static ClientId getOwnerId() { return session().owner(); }
    public static ClientId getCurrentOrNull() { return session().current(); }
    public static ClientId getCurrent() {
        var scope = session();
        var current = scope.current();
        return current == null ? scope.local : current;
    }
    public static String getCurrentValue() { return getCurrent().value; }
    public static boolean isCurrentlyUnderLocalId() { return isLocal(getCurrentOrNull()); }
    public static boolean isLocal(ClientId id) {
        if (id == null) return true;
        var scope = session();
        return id.equals(scope.local) || scope.aliased(id);
    }
    public static void overrideLocalId(ClientId id) { session().local = Objects.requireNonNull(id); }
    public static void overrideOwnerId(ClientId id, Disposable parent) { session().overrideOwner(id, parent); }

    public static AccessToken withClientId(ClientId id) {
        if (id == null) return AccessToken.EMPTY_ACCESS_TOKEN;
        return session().enter(id);
    }
    public static AccessToken withExplicitClientId(ClientId id) { return session().enter(id); }
    public static AccessToken withClientId(String value) { return withClientId(value == null ? null : new ClientId(value)); }
    public static AccessToken withExplicitClientId(String value) {
        return withExplicitClientId(value == null ? null : new ClientId(value));
    }
    public static <T> T withClientId(ClientId id, Function0<? extends T> action) {
        try (var token = withClientId(id)) { return action.invoke(); }
    }
    public static <T> T withExplicitClientId(ClientId id, Function0<? extends T> action) {
        try (var token = withExplicitClientId(id)) { return action.invoke(); }
    }

    private record Capture(WeakReference<Session> owner, ClientId id) {
        static Capture current() {
            var scope = session();
            return new Capture(new WeakReference<>(scope), scope.current());
        }
        AccessToken enter() {
            var original = owner.get();
            return original != null && original == session() ? original.enter(id) : AccessToken.EMPTY_ACCESS_TOKEN;
        }
    }
    public static Runnable decorateRunnable(Runnable body) {
        Objects.requireNonNull(body);
        var capture = Capture.current();
        return () -> { try (var token = capture.enter()) { body.run(); } };
    }
    public static <T> Callable<T> decorateCallable(Callable<T> body) {
        Objects.requireNonNull(body);
        var capture = Capture.current();
        return () -> { try (var token = capture.enter()) { return body.call(); } };
    }
    public static <T, R> Function<T, R> decorateFunction(Function<T, R> body) {
        Objects.requireNonNull(body);
        var capture = Capture.current();
        return value -> { try (var token = capture.enter()) { return body.apply(value); } };
    }
    public static <T, U> BiConsumer<T, U> decorateBiConsumer(BiConsumer<T, U> body) {
        Objects.requireNonNull(body);
        var capture = Capture.current();
        return (a, b) -> { try (var token = capture.enter()) { body.accept(a, b); } };
    }

    public static final class Companion {
        private Companion() {}
        public ClientId getDefaultLocalId() { return HOST; }
        public ClientId getLocalId() { return ClientId.getLocalId(); }
        public ClientId getOwnerId() { return ClientId.getOwnerId(); }
        public ClientId getCurrent() { return ClientId.getCurrent(); }
        public String getCurrentValue() { return ClientId.getCurrentValue(); }
        public ClientId getCurrentOrNull() { return ClientId.getCurrentOrNull(); }
        public boolean isCurrentlyUnderLocalId() { return ClientId.isCurrentlyUnderLocalId(); }
        public boolean isLocal(ClientId id) { return ClientId.isLocal(id); }
        public boolean isFakeLocalId(ClientId id) { return session().aliased(id); }
        public boolean isFakeLocalId(String value) { return value != null && isFakeLocalId(new ClientId(value)); }
        public void addFakeLocalId(ClientId id, Disposable parent) { session().alias(id, parent); }
        public void overrideLocalId(ClientId id) { ClientId.overrideLocalId(id); }
        public void overrideOwnerId(ClientId id, Disposable parent) { ClientId.overrideOwnerId(id, parent); }
        public AccessToken withClientId(ClientId id) { return ClientId.withClientId(id); }
        public AccessToken withClientId(String value) { return ClientId.withClientId(value); }
        public AccessToken withExplicitClientId(ClientId id) { return ClientId.withExplicitClientId(id); }
        public AccessToken withExplicitClientId(String value) { return ClientId.withExplicitClientId(value); }
        public <T> T withClientId(ClientId id, Function0<? extends T> body) { return ClientId.withClientId(id, body); }
        public <T> T withExplicitClientId(ClientId id, Function0<? extends T> body) {
            return ClientId.withExplicitClientId(id, body);
        }
        public Runnable decorateRunnable(Runnable body) { return ClientId.decorateRunnable(body); }
        public <T> Callable<T> decorateCallable(Callable<T> body) { return ClientId.decorateCallable(body); }
        public <T, R> Function<T, R> decorateFunction(Function<T, R> body) { return ClientId.decorateFunction(body); }
        public <T, U> BiConsumer<T, U> decorateBiConsumer(BiConsumer<T, U> body) {
            return ClientId.decorateBiConsumer(body);
        }
        public CoroutineContext coroutineContext() { return ClientIdKt.asContextElement(getCurrent()); }
    }
}
