package com.intellij.util.ui;

import com.intellij.openapi.application.CoroutinesKt;
import com.intellij.openapi.application.PluginLoaderContext;
import java.awt.Component;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.SwingUtilities;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineDispatcher;
import kotlinx.coroutines.CoroutineName;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.CoroutineStart;
import kotlinx.coroutines.Dispatchers;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.SupervisorKt;
import potpourri.WindowPool;

public final class UiScopeKt {
    private UiScopeKt() {}

    public static Job launchOnShow(Component component, String name, CoroutineContext context,
            Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block) {
        return launch(component, name, context, block, false);
    }

    public static Job launchOnceOnShow(Component component, String name, CoroutineContext context,
            Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block) {
        return launch(component, name, context, block, true);
    }

    public static Job launchOnceOnShow$default(Component component, String name, CoroutineContext context,
            Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block, int mask, Object marker) {
        return launchOnceOnShow(component, name, (mask & 2) != 0 ? EmptyCoroutineContext.INSTANCE : context, block);
    }

    private static Job launch(Component component, String name, CoroutineContext context,
            Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block, boolean once) {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Component visibility must be observed on the EDT");
        Objects.requireNonNull(component);
        Objects.requireNonNull(block);
        var loader = WindowPool.pluginCallerLoader();
        var lifetime = SupervisorKt.SupervisorJob((Job) context.get(Job.Key));
        if (WindowPool.isWindowDisposed(loader)) {
            lifetime.cancel(null);
            return lifetime;
        }
        var window = WindowPool.currentUiProjection();
        var dispatcher = window != null && !once ? modalDispatcher(window) : CoroutinesKt.getUI(Dispatchers.INSTANCE);
        var scope = kotlinx.coroutines.CoroutineScopeKt.CoroutineScope(
                dispatcher.plus(context).plus(new CoroutineName(name))
                        .plus(new PluginLoaderContext(loader)).plus(lifetime));
        var registration = new Registration(component, window, lifetime, scope, block, once);
        lifetime.invokeOnCompletion(failure -> {
            SwingUtilities.invokeLater(registration::detach);
            return Unit.INSTANCE;
        });
        if (window == null) {
            component.addHierarchyListener(registration);
            registration.update(component.isShowing());
        } else {
            window.register(registration);
        }
        return lifetime;
    }

    public static Job launchOnShow$default(Component component, String name, CoroutineContext context,
            Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block, int mask, Object marker) {
        return launchOnShow(component, name, (mask & 2) != 0 ? EmptyCoroutineContext.INSTANCE : context, block);
    }

    // Only launch() calls this on the EDT. Do not initialize a coroutine
    // dispatcher when a Java-only plugin creates a window projection.
    private static CoroutineDispatcher modalDispatcher(Projection window) {
        if (window.dispatcher == null) window.dispatcher = new CoroutineDispatcher() {
            @Override public boolean isDispatchNeeded(CoroutineContext context) { return true; }

            @Override public void dispatch(CoroutineContext context, Runnable block) {
                if (SwingUtilities.isEventDispatchThread() && window.modalStarts != null)
                    window.modalStarts.addLast(block);
                else
                    dispatchYield(context, block);
            }

            @Override public void dispatchYield(CoroutineContext context, Runnable block) {
                // Yielding and work scheduled outside the opening frame retain their normal EDT turn.
                com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(block);
            }
        };
        return (CoroutineDispatcher) window.dispatcher;
    }

    /** Visibility emitted by one bridge window, independent of Swing's native displayability. */
    public static final class Projection {
        private final List<Registration> registrations = new ArrayList<>();
        private Set<Component> visible = Set.of();
        private boolean closed;
        private ArrayDeque<Runnable> modalStarts;
        // A plain Swing window can run without Kotlin on the class path.
        private Object dispatcher;

        private void register(Registration registration) {
            if (closed) {
                registration.lifetime.cancel(null);
                return;
            }
            registrations.add(registration);
            registration.update(visible.contains(registration.component));
        }

        public void show(Set<Component> components) {
            if (closed) return;
            visible = components;
            for (var registration : List.copyOf(registrations))
                registration.update(visible.contains(registration.component));
        }

        /** Install EDT subscriptions before the first projected modal input can arrive. */
        public void showModal(Set<Component> components) {
            if (modalStarts != null) {
                show(components);
                return;
            }
            var starts = new ArrayDeque<Runnable>();
            modalStarts = starts;
            try {
                show(components);
                // Launch returns the Job before a body runs. Child dispatches and registrations
                // can enqueue more work without reentering the current launch or the live registry.
                while (!starts.isEmpty()) starts.removeFirst().run();
            } finally {
                modalStarts = null;
                while (!starts.isEmpty())
                    com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(starts.removeFirst());
            }
        }

        public void hide() { show(Set.of()); }

        /** Permanently release the registrations owned by a disposed component subtree. */
        public void retire(Component root) {
            if (root == null) return;
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeLater(() -> retire(root));
                return;
            }
            if (closed) return;
            // Do not call cancellation callbacks while iterating the live registry.
            var removed = new ArrayList<Registration>();
            registrations.removeIf(registration -> {
                if (!within(registration.component, root)) return false;
                removed.add(registration);
                return true;
            });
            if (visible.stream().anyMatch(component -> within(component, root))) {
                Set<Component> remaining = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                for (var component : visible) {
                    if (!within(component, root)) remaining.add(component);
                }
                visible = remaining;
            }
            for (var registration : removed) registration.lifetime.cancel(null);
        }

        private static boolean within(Component component, Component root) {
            return component == root || SwingUtilities.isDescendingFrom(component, root);
        }

        public void close() {
            closed = true;
            visible = Set.of();
            var retiring = List.copyOf(registrations);
            registrations.clear();
            for (var registration : retiring) registration.lifetime.cancel(null);
        }
    }

    private static final class Registration implements HierarchyListener {
        private final Component component;
        private final Projection window;
        private final Job lifetime;
        private final CoroutineScope scope;
        private final Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block;
        private final boolean once;
        private volatile boolean entered;
        private Job active;
        private boolean showing;
        private boolean startPending;

        Registration(Component component, Projection window, Job lifetime, CoroutineScope scope,
                     Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> block, boolean once) {
            this.component = component;
            this.window = window;
            this.lifetime = lifetime;
            this.scope = scope;
            this.block = block;
            this.once = once;
        }

        void update(boolean visible) {
            if (showing == visible) return;
            showing = visible;
            startPending = visible;
            if (visible) start();
            else if (active != null) active.cancel(null);
        }

        private void start() {
            if (!startPending || active != null || !lifetime.isActive()) return;
            startPending = false;
            active = BuildersKt.launch(scope, EmptyCoroutineContext.INSTANCE, CoroutineStart.DEFAULT, (child, continuation) -> {
                // Cancellation before dispatch must not consume the first show.
                entered = true;
                return block.invoke(child, continuation);
            });
            active.invokeOnCompletion(failure -> {
                if (once && entered) lifetime.cancel(null);
                SwingUtilities.invokeLater(() -> {
                    active = null;
                    start();
                });
                return Unit.INSTANCE;
            });
        }

        @Override public void hierarchyChanged(HierarchyEvent event) {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0)
                update(component.isShowing());
        }

        void detach() {
            if (window == null) component.removeHierarchyListener(this);
            else window.registrations.remove(this);
        }
    }
}
