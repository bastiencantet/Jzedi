package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;

public final class Disposer {
    private static final Map<ClassLoader, Disposer> sessions = new IdentityHashMap<>();
    private final Map<Disposable, List<Disposable>> children = new IdentityHashMap<>();
    private final Map<Disposable, Disposable> parents = new IdentityHashMap<>();
    private final Set<Disposable> disposing = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ReferenceQueue<Disposable> collected = new ReferenceQueue<>();
    private final Set<DisposedReference> disposed = new HashSet<>();
    private boolean draining;
    private boolean retired;

    private static final class DisposedReference extends WeakReference<Disposable> {
        private final int hash;

        DisposedReference(Disposable resource, ReferenceQueue<Disposable> queue) {
            super(resource, queue);
            hash = System.identityHashCode(resource);
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            if (other == this) return true;
            var resource = get();
            return resource != null && other instanceof DisposedReference reference && resource == reference.get();
        }
    }
    private static Disposer scope(ClassLoader loader, boolean create) {
        // A window owns its disposal tree. Late callbacks must not root the loader in the static registry.
        var window = potpourri.WindowPool.windowDisposer(loader);
        if (window != null) return window;
        synchronized (Disposer.class) {
            return create ? sessions.computeIfAbsent(loader, ignored -> new Disposer()) : sessions.get(loader);
        }
    }

    private static Disposer current() {
        return scope(potpourri.WindowPool.pluginCallerLoader(), true);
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
        Objects.requireNonNull(parent);
        Objects.requireNonNull(child);
        // A late reference to a closed project must not create another registry for its window.
        if (parent instanceof CheckedDisposable owner && owner.isDisposed()) return false;
        return current().attach(parent, child);
    }

    /** Bind a disconnect callback to the tree that owns the registration. */
    public static Runnable registerWithDisposal(Disposable parent, Disposable child) {
        Objects.requireNonNull(parent);
        Objects.requireNonNull(child);
        if (parent instanceof CheckedDisposable checked && checked.isDisposed())
            throw new IllegalStateException("Parent disposed");
        var loader = potpourri.WindowPool.pluginCallerLoader();
        var scope = scope(loader, true);
        if (!scope.attach(parent, child))
            throw new IllegalStateException("Parent disposed or child being disposed");
        return () -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try { scope.close(child); }
            finally { thread.setContextClassLoader(previous); }
        };
    }

    private boolean attach(Disposable parent, Disposable child) {
        synchronized (this) {
            expungeCollected();
            if (retired || isMarkedDisposed(parent) || disposing.contains(child)) return false;
            if (draining && !com.intellij.openapi.application.CoroutineCancellation.owns(this)) return false;
            for (var ancestor = parent; ancestor != null; ancestor = parents.get(ancestor)) {
                if (ancestor == child) throw new IllegalArgumentException("A disposal tree cannot contain a cycle");
            }
            if (parents.get(child) == parent) return true;
            unlink(child);
            disposed.remove(new DisposedReference(child, null));
            if (child instanceof Scope checked) checked.disposed = false;
            parents.put(child, parent);
            children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(child);
            return true;
        }
    }
    public static void register(Disposable parent, Disposable child) {
        if (!tryRegister(parent, child)) throw new IllegalStateException("Parent disposed or child being disposed");
    }
    public static void dispose(Disposable resource) { current().close(Objects.requireNonNull(resource)); }

    public static boolean isDisposed(Disposable resource) {
        Objects.requireNonNull(resource);
        if (resource instanceof CheckedDisposable checked && checked.isDisposed()) return true;
        var loader = potpourri.WindowPool.pluginCallerLoader();
        var scope = scope(loader, false);
        if (scope == null) return false;
        synchronized (scope) {
            scope.expungeCollected();
            return scope.isMarkedDisposed(resource);
        }
    }

    private boolean isMarkedDisposed(Disposable resource) {
        return (resource instanceof CheckedDisposable checked && checked.isDisposed())
                || disposed.contains(new DisposedReference(resource, null));
    }

    private void expungeCollected() {
        for (var reference = collected.poll(); reference != null; reference = collected.poll())
            disposed.remove(reference);
    }

    private void unlink(Disposable resource) {
        var parent = parents.remove(resource);
        if (parent == null) return;
        var siblings = children.get(parent);
        if (siblings == null) return;
        siblings.removeIf(child -> child == resource);
        if (siblings.isEmpty()) children.remove(parent);
    }

    private void collect(Disposable resource, List<Disposable> order) {
        if (!disposed.add(new DisposedReference(resource, collected))) return;
        disposing.add(resource);
        var nested = children.remove(resource);
        if (nested != null) {
            for (int i = nested.size() - 1; i >= 0; i--) {
                var child = nested.get(i);
                parents.remove(child);
                collect(child, order);
            }
        }
        order.add(resource);
    }

    private void close(Disposable resource) {
        var order = new ArrayList<Disposable>();
        synchronized (this) {
            expungeCollected();
            unlink(resource);
            collect(resource, order);
        }
        runDisposal(order);
    }

    private void runDisposal(List<Disposable> order) {
        try {
            for (int i = order.size() - 1; i >= 0; i--) {
                if (order.get(i) instanceof Disposable.Parent parent) {
                    try { parent.beforeTreeDispose(); }
                    catch (RuntimeException | LinkageError error) { System.err.println(error); }
                }
            }
            for (var disposable : order) {
                try { disposable.dispose(); }
                catch (RuntimeException | LinkageError error) { System.err.println(error); }
            }
        } finally {
            synchronized (this) { order.forEach(disposing::remove); }
        }
    }
    public static void disposeWindowResources(ClassLoader loader) {
        var window = potpourri.WindowPool.windowDisposer(loader);
        if (window != null) {
            // Ordinary registrations stop here, including those from disposal callbacks.
            // Resources of a still-running service job are swept by release before its JAR closes.
            window.closeRoots(Sweep.DRAIN);
            return;
        }
        var scope = scope(loader, false);
        if (scope != null) scope.closeRoots(Sweep.REUSABLE);
    }

    private enum Sweep { REUSABLE, DRAIN, RETIRE }

    private void closeRoots(Sweep sweep) {
        var order = new ArrayList<Disposable>();
        synchronized (this) {
            if (sweep == Sweep.DRAIN) draining = true;
            if (sweep == Sweep.RETIRE) retired = true;
            expungeCollected();
            var roots = children.keySet().stream().filter(root -> !parents.containsKey(root)).toList();
            for (var root : roots) collect(root, order);
        }
        runDisposal(order);
    }

    public static void release(ClassLoader loader) {
        var window = potpourri.WindowPool.windowDisposer(loader);
        if (window != null) {
            window.closeRoots(Sweep.RETIRE);
            return;
        }
        try { disposeWindowResources(loader); }
        finally { synchronized (Disposer.class) { sessions.remove(loader); } }
    }
}
