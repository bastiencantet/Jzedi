package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import java.util.*;

public final class Disposer {
    private static final Map<ClassLoader, Disposer> sessions = new IdentityHashMap<>();
    private final Map<Disposable, List<Disposable>> children = new IdentityHashMap<>();
    private final Set<Disposable> disposed = Collections.newSetFromMap(new IdentityHashMap<>());
    private static synchronized Disposer current() {
        return sessions.computeIfAbsent(potpourri.WindowPool.pluginCallerLoader(), ignored -> new Disposer());
    }
    private static final class Scope implements CheckedDisposable {
        private final String name;
        private volatile boolean disposed;

        Scope(String name) { this.name = Objects.requireNonNull(name); }
        public boolean isDisposed() { return disposed; }
        public void dispose() { disposed = true; }
        @Override public String toString() { return name; }
    }

    public static Disposable newDisposable() { return newDisposable("Disposable"); }
    public static Disposable newDisposable(String name) { return new Scope(name); }
    public static Disposable newDisposable(Disposable parent) { return newCheckedDisposable(parent); }
    public static CheckedDisposable newCheckedDisposable(Disposable parent) {
        var scope = new Scope("Disposable");
        register(parent, scope);
        return scope;
    }

    public static boolean tryRegister(Disposable parent, Disposable child) {
        var scope = current();
        synchronized (scope) {
            if (scope.disposed.contains(parent) || parent instanceof CheckedDisposable d && d.isDisposed()) return false;
            scope.children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(child);
            return true;
        }
    }
    public static void register(Disposable parent, Disposable child) {
        if (!tryRegister(parent, child)) throw new IllegalStateException("Parent already disposed");
    }
    public static void dispose(Disposable resource) { current().close(resource); }
    private void close(Disposable resource) {
        List<Disposable> nested;
        synchronized (this) {
            if (!disposed.add(resource)) return;
            nested = children.remove(resource);
        }
        if (nested != null) for (int i = nested.size() - 1; i >= 0; i--) close(nested.get(i));
        try { resource.dispose(); } catch (RuntimeException | LinkageError error) { System.err.println(error); }
    }
    public static void disposeWindowResources(ClassLoader loader) {
        Disposer scope;
        synchronized (Disposer.class) { scope = sessions.get(loader); }
        if (scope == null) return;
        List<Disposable> roots;
        synchronized (scope) { roots = List.copyOf(scope.children.keySet()); }
        for (var root : roots) scope.close(root);
    }

    public static void release(ClassLoader loader) {
        try { disposeWindowResources(loader); }
        finally { synchronized (Disposer.class) { sessions.remove(loader); } }
    }
}
