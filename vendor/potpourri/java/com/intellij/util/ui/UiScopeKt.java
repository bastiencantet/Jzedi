package com.intellij.util.ui;

import com.intellij.openapi.application.CoroutinesKt;
import com.intellij.openapi.application.PluginLoaderContext;
import java.awt.Component;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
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
        var scope = kotlinx.coroutines.CoroutineScopeKt.CoroutineScope(
                CoroutinesKt.getUI(Dispatchers.INSTANCE).plus(context).plus(new CoroutineName(name))
                        .plus(new PluginLoaderContext(loader)).plus(lifetime));
        var window = WindowPool.currentUiProjection();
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

    /** Visibility emitted by one bridge window, independent of Swing's native displayability. */
    public static final class Projection {
        private final List<Registration> registrations = new ArrayList<>();
        private Set<Component> visible = Set.of();
        private boolean closed;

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
            for (var registration : registrations)
                registration.update(visible.contains(registration.component));
        }

        public void hide() { show(Set.of()); }

        public void close() {
            closed = true;
            visible = Set.of();
            for (var registration : registrations) registration.lifetime.cancel(null);
            registrations.clear();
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
