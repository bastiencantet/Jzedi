package com.intellij.openapi.application;

import com.intellij.execution.services.ServiceViewActionUtils;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.Toggleable;
import com.intellij.openapi.project.Project;
import java.awt.datatransfer.Transferable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.ThreadContextElement;
import potpourri.WindowClipboardCapture;
import potpourri.WindowHost;
import potpourri.WindowPool;

public final class ServiceActionExecution {
    public static final DataKey<Object> SELECTION_KEY = DataKey.create("potpourri.serviceActionSelection");
    public static final DataKey<BooleanSupplier> CONFIRMATION_SELECTION =
            DataKey.create("potpourri.serviceConfirmationSelection");

    private static final ThreadLocal<Invocation> current = new ThreadLocal<>();
    private record Selection(Project project, BooleanSupplier isCurrent) {}
    private static final ThreadLocal<Selection> resumedSelection = new ThreadLocal<>();
    private record ClipboardWriter(WindowClipboardCapture capture, Consumer<Consumer<Boolean>> completion) {}
    private static final ThreadLocal<ClipboardWriter> clipboardWriter = new ThreadLocal<>();

    private static void setClipboardWriter(ClipboardWriter writer) {
        if (writer == null) clipboardWriter.remove();
        else clipboardWriter.set(writer);
    }

    public static void runActionBody(Runnable body) {
        var previous = clipboardWriter.get();
        var action = current.get();
        var capture = action == null ? null : action.clipboard;
        setClipboardWriter(capture == null ? null : new ClipboardWriter(capture, done -> done.accept(true)));
        try { body.run(); }
        finally { setClipboardWriter(previous); }
    }

    public static void clipboardWritten(Transferable value) {
        var writer = clipboardWriter.get();
        if (writer != null)
            writer.capture().write(WindowPool.currentWindowProject(), WindowPool.currentUiProjection(),
                    value, writer.completion());
    }

    static final class ClipboardContext extends AbstractCoroutineContextElement
            implements ThreadContextElement<ClipboardWriter> {
        private static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
        private final WindowClipboardCapture capture;

        private ClipboardContext(WindowClipboardCapture capture) {
            super(KEY);
            this.capture = capture;
        }

        static CoroutineContext attach(Invocation action, CoroutineContext context) {
            var writer = clipboardWriter.get();
            return writer != null && writer.capture() == action.clipboard
                    ? context.plus(new ClipboardContext(writer.capture())) : context;
        }

        @Override public ClipboardWriter updateThreadContext(CoroutineContext context) {
            var previous = clipboardWriter.get();
            var job = (Job) context.get(Job.Key);
            setClipboardWriter(job == null || !job.isActive() ? null : new ClipboardWriter(capture, done -> {
                job.invokeOnCompletion(failure -> {
                    done.accept(failure == null);
                    return kotlin.Unit.INSTANCE;
                });
            }));
            return previous;
        }

        @Override public void restoreThreadContext(CoroutineContext context, ClipboardWriter previous) {
            setClipboardWriter(previous);
        }
    }

    public static BooleanSupplier confirmationSelection(Project project) {
        var running = current.get();
        var selection = running == null ? resumedSelection.get() : running.selection;
        return selection != null && selection.project() == project ? selection.isCurrent() : null;
    }

    // Swing delivers unrelated events on the calling thread during a modal
    // loop. Only the original coroutine may reinstall its selection.
    public static boolean enterModalLoop(java.awt.SecondaryLoop loop) {
        var caller = current.get();
        var selection = resumedSelection.get();
        var clipboard = clipboardWriter.get();
        current.remove();
        resumedSelection.remove();
        clipboardWriter.remove();
        try {
            return loop.enter();
        } finally {
            if (caller != null) current.set(caller);
            else current.remove();
            if (selection != null) resumedSelection.set(selection);
            else resumedSelection.remove();
            setClipboardWriter(clipboard);
        }
    }

    // Keep Kotlin types off Invocation's signatures. Java-only tool windows
    // also use the tracker, even when no coroutine runtime is installed.
    static final class ConfirmationContext extends AbstractCoroutineContextElement
            implements ThreadContextElement<Selection> {
        private static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
        private final Selection selection;

        static CoroutineContext attach(Invocation action, CoroutineContext context) {
            return action.selection == null ? context : context.plus(new ConfirmationContext(action.selection));
        }

        static CoroutineContext attachForProject(Project project, CoroutineContext context) {
            var guard = project == null ? null : confirmationSelection(project);
            return guard == null ? context : context.plus(new ConfirmationContext(new Selection(project, guard)));
        }

        private ConfirmationContext(Selection selection) {
            super(KEY);
            this.selection = selection;
        }

        @Override public Selection updateThreadContext(CoroutineContext ignored) {
            var previous = resumedSelection.get();
            resumedSelection.set(selection);
            return previous;
        }

        @Override public void restoreThreadContext(CoroutineContext ignored, Selection previous) {
            if (previous == null) resumedSelection.remove();
            else resumedSelection.set(previous);
        }
    }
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
        private final Selection selection;
        private WindowClipboardCapture clipboard;
        private Object context;
        private Runnable finishScope;

        Invocation(ApplicationManager owner, Runnable finished, Selection selection) {
            this.owner = owner;
            this.finished = finished;
            this.selection = selection;
        }

        Object context() { return context; }

        void attach(Object context, Runnable finishScope) {
            this.context = context;
            this.finishScope = finishScope;
        }

        private void end(boolean success) {
            if (finishScope == null) finished(success);
            else {
                if (!success && clipboard != null) clipboard.finish(false);
                finishScope.run();
            }
        }

        void finished(boolean success) {
            if (clipboard != null) clipboard.finish(success);
            finished.run();
        }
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
            var changed = WindowPool.uiChangeNotifier();
            var guard = event.getData(CONFIRMATION_SELECTION);
            var selection = guard == null ? null : new Selection(event.getProject(), guard);
            invocation = new Invocation(owner, () -> {
                tracker.pending.remove(key);
                changed.run();
            }, selection);
            if (tracker.pending.putIfAbsent(key, invocation) != null) return false;
        }

        var previous = current.get();
        if (invocation == null) current.remove();
        else current.set(invocation);
        var previousClipboard = clipboardWriter.get();
        clipboardWriter.remove();
        boolean success = false;
        try {
            if (invocation != null && invocation.selection != null) {
                var selection = invocation.selection;
                invocation.clipboard = WindowHost.beginClipboardAction(selection.project(), selection.isCurrent());
            }
            operation.run();
            success = true;
        } finally {
            if (previous == null) current.remove();
            else current.set(previous);
            setClipboardWriter(previousClipboard);
            if (invocation != null) invocation.end(success);
        }
        return true;
    }
}
