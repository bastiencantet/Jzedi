package com.intellij.openapi.application;

import com.intellij.execution.services.ServiceViewActionUtils;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.Toggleable;
import com.intellij.openapi.project.Project;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public final class ServiceActionExecution {
    public static final DataKey<Object> SELECTION_KEY = DataKey.create("potpourri.serviceActionSelection");

    private static final ThreadLocal<Invocation> current = new ThreadLocal<>();
    private final ConcurrentHashMap<Key, Invocation> pending = new ConcurrentHashMap<>();

    // Target equality belongs to the plugin and can change when a resource changes state.
    private record Identity(Object value) {
        @Override public boolean equals(Object other) {
            return other instanceof Identity identity && value == identity.value;
        }

        @Override public int hashCode() { return System.identityHashCode(value); }
    }

    private record Key(Object action, Identity project, Object selection) {
        static Key forEvent(AnAction action, AnActionEvent event) {
            if ((!event.isFromActionToolbar() && !event.isFromContextMenu()) || action instanceof Toggleable
                    || event.getData(ServiceViewActionUtils.CONTRIBUTORS_KEY) == null) return null;
            var project = event.getProject();
            var items = event.getData(PlatformCoreDataKeys.SELECTED_ITEMS);
            if (project == null || items == null || items.length == 0) return null;
            var id = event.getActionManager().getId(action);
            var selection = event.getData(SELECTION_KEY);
            if (selection == null) {
                var identities = new ArrayList<Identity>(items.length);
                for (var item : items) identities.add(new Identity(item));
                selection = List.copyOf(identities);
            }
            return new Key(id == null ? new Identity(action) : id, new Identity(project), selection);
        }
    }

    static final class Invocation {
        private final ApplicationManager owner;
        private final Runnable finished;
        private Object context;
        private Runnable finishScope;

        Invocation(ApplicationManager owner, Runnable finished) {
            this.owner = owner;
            this.finished = finished;
        }

        Object context() { return context; }

        void attach(Object context, Runnable finishScope) {
            this.context = context;
            this.finishScope = finishScope;
        }

        private void end() {
            if (finishScope == null) finished.run();
            else finishScope.run();
        }

        void finished() { finished.run(); }
    }

    static Invocation forOwner(ApplicationManager owner) {
        var running = current.get();
        return running != null && running.owner == owner ? running : null;
    }

    public static boolean isRunning(AnAction action, AnActionEvent event) {
        var key = Key.forEvent(action, event);
        if (key == null) return false;
        var tracker = ApplicationManager.getApplication().getServiceIfCreated(ServiceActionExecution.class);
        return tracker != null && tracker.pending.containsKey(key);
    }

    public static boolean perform(AnAction action, AnActionEvent event, Runnable operation) {
        var key = Key.forEvent(action, event);
        Invocation invocation = null;
        if (key != null) {
            var owner = (ApplicationManager) ApplicationManager.getApplication();
            var tracker = owner.getService(ServiceActionExecution.class);
            var changed = potpourri.WindowPool.uiChangeNotifier();
            invocation = new Invocation(owner, () -> {
                tracker.pending.remove(key);
                changed.run();
            });
            if (tracker.pending.putIfAbsent(key, invocation) != null) return false;
        }

        var previous = current.get();
        if (invocation == null) current.remove();
        else current.set(invocation);
        try {
            operation.run();
        } finally {
            if (previous == null) current.remove();
            else current.set(previous);
            if (invocation != null) invocation.end();
        }
        return true;
    }
}
