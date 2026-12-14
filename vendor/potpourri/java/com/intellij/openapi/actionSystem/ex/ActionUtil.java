package com.intellij.openapi.actionSystem.ex;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ServiceActionExecution;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import potpourri.ServiceActionUpdates;
import potpourri.WindowPool;

public final class ActionUtil {
    public static final Key<Boolean> HIDE_DROPDOWN_ICON = Key.create("hideDropdownIcon");
    public static final Key<Boolean> HIDE_DISABLED_CHILDREN = Key.create("HIDE_DISABLED_CHILDREN");
    public static final Key<Boolean> SUPPRESS_SUBMENU = Key.create("suppressSubmenu");
    public static final Key<Boolean> SHOW_ICON_IN_MAIN_MENU = Key.create("showIconInMainMenu");
    public static final Key<String> SECONDARY_TEXT = Key.create("secondaryText");
    public static final Key<Icon> SECONDARY_ICON = Key.create("secondaryIcon");
    public static final Key<String> POPUP_AD_TEXT = Key.create("popupAdText");

    private ActionUtil() {}

    public static AnAction wrap(String actionId) {
        var manager = ActionManager.getInstance();
        return new AnAction() {
            @Override public ActionUpdateThread getActionUpdateThread() {
                var action = manager.getAction(actionId);
                return action == null || action == this
                        ? super.getActionUpdateThread() : action.getActionUpdateThread();
            }

            @Override public void update(AnActionEvent event) {
                var action = manager.getAction(actionId);
                if (action == null || action == this) {
                    event.getPresentation().setEnabledAndVisible(false);
                    return;
                }
                event.getPresentation().copyFrom(event.getUpdateSession().presentation(action));
            }

            @Override public void actionPerformed(AnActionEvent event) {
                var action = manager.getAction(actionId);
                if (action == null || action == this) return;
                var child = event.forChild(action);
                action.update(child);
                performAction(action, child);
            }
        };
    }

    public static AnActionResult performAction(AnAction action, AnActionEvent event) {
        return performAction(action, event, () -> true);
    }

    public static AnActionResult performAction(AnAction action, AnActionEvent event, BooleanSupplier isCurrent) {
        return performAction(action, event, isCurrent, isCurrent);
    }

    /** Allows command owners to revalidate their live action model after action listeners run. */
    public static AnActionResult performAction(AnAction action, AnActionEvent event,
                                               BooleanSupplier canDispatch, BooleanSupplier canEnterBody) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Actions require the Swing dispatch thread");
        if (!event.getPresentation().isEnabledAndVisible() || !canDispatch.getAsBoolean())
            return AnActionResult.IGNORED;
        var result = new AnActionResult[]{AnActionResult.IGNORED};
        ServiceActionExecution.perform(action, event, () -> {
            var events = ApplicationManager.getApplication().getMessageBus().syncPublisher(AnActionListener.TOPIC);
            events.beforeActionPerformed(action, event);
            if (canEnterBody.getAsBoolean()) {
                ServiceActionExecution.runActionBody(() -> action.actionPerformed(event));
                result[0] = AnActionResult.PERFORMED;
            }
            events.afterActionPerformed(action, event, result[0]);
        });
        return result[0];
    }

    public static void invokeAction(AnAction action, Component component, String place,
                                    InputEvent input, Runnable onPerformed) {
        Runnable invoke = () -> {
            var result = invokeFromComponent(action, component, place, input, component::isEnabled);
            if (result == AnActionResult.PERFORMED && onPerformed != null) onPerformed.run();
        };
        if (SwingUtilities.isEventDispatchThread()) invoke.run();
        else ApplicationManager.getApplication().invokeLater(invoke);
    }

    public static void invokeComponentShortcut(AnAction action, Component component, InputEvent input,
                                               BooleanSupplier ownsBinding) {
        invokeFromComponent(action, component, "KeyboardShortcut", input, ownsBinding);
    }

    private static AnActionResult invokeFromComponent(AnAction action, Component component, String place,
                                                       InputEvent input, BooleanSupplier isCurrent) {
        if (!isCurrent.getAsBoolean()) return AnActionResult.IGNORED;
        var manager = DataManager.getInstance();
        var owner = WindowPool.callerWindowOwner();
        DataContext context;
        ComponentTarget target;
        BooleanSupplier selection;
        try {
            context = manager.getDataContext(component);
            target = ComponentTarget.capture(component, context);
            selection = ServiceActionExecution.CONFIRMATION_SELECTION.getData(context);
        } catch (CancellationException expired) {
            return AnActionResult.IGNORED;
        }
        BooleanSupplier current = () -> isCurrent.getAsBoolean() && target.isLive(component, owner)
                && (selection == null || selection.getAsBoolean());
        var updates = new ServiceActionUpdates(current, (candidate, data) ->
                AnActionEvent.createFromAnAction(candidate, input, place, data));
        var data = new AtomicReference<>(context);
        DataContext dispatchData = key -> data.get().getData(key);
        AnActionEvent candidate;
        try {
            candidate = updates.update(action, dispatchData);
            if (!candidate.getPresentation().isEnabledAndVisible()
                    || !target.matches(component, manager.getDataContext(component))) return AnActionResult.IGNORED;
        } catch (CancellationException expired) {
            return AnActionResult.IGNORED;
        }

        // The worker-facing update context is only valid within the update deadline.
        var event = candidate.getDataContext() == dispatchData ? candidate
                : AnActionEvent.createFromAnAction(action, input, place, dispatchData);
        if (event != candidate) event.getPresentation().copyFrom(candidate.getPresentation());
        return performAction(action, event, current, () -> {
            if (!current.getAsBoolean() || !event.getPresentation().isEnabledAndVisible()) return false;
            try {
                var latest = manager.getDataContext(component);
                if (!target.matches(component, latest)) return false;
                var updated = updates.update(action, latest);
                if (!updated.getPresentation().isEnabledAndVisible()
                        || !target.matches(component, manager.getDataContext(component))
                        || !event.getPresentation().isEnabledAndVisible() || !current.getAsBoolean()) return false;
                data.set(latest);
                return true;
            } catch (CancellationException expired) {
                return false;
            }
        });
    }

    private record ComponentTarget(Container parent, Project project, ToolWindow window,
                                  ContentManager contents, Content content, Object item, Object[] items) {
        static ComponentTarget capture(Component component, DataContext data) {
            var window = PlatformDataKeys.TOOL_WINDOW.getData(data);
            var contents = PlatformDataKeys.TOOL_WINDOW_CONTENT_MANAGER.getData(data);
            if (contents == null && window != null && !window.isDisposed()) contents = window.getContentManager();
            var items = PlatformCoreDataKeys.SELECTED_ITEMS.getData(data);
            return new ComponentTarget(component.getParent(), CommonDataKeys.PROJECT.getData(data), window,
                    contents, contents == null || contents.isDisposed() ? null : contents.getSelectedContent(),
                    PlatformCoreDataKeys.SELECTED_ITEM.getData(data), items == null ? null : items.clone());
        }

        boolean isLive(Component component, ClassLoader owner) {
            return component.isVisible() && component.getParent() == parent
                    && (project == null || !project.isDisposed())
                    && (owner == null || !WindowPool.isWindowDisposed(owner)
                        && (project == null || WindowPool.windowProjectOf(owner) == project))
                    && (window == null || !window.isDisposed())
                    && (contents == null || !contents.isDisposed() && contents.getSelectedContent() == content);
        }

        boolean matches(Component component, DataContext data) {
            var latest = capture(component, data);
            return parent == latest.parent && project == latest.project && window == latest.window
                    && contents == latest.contents && content == latest.content && item == latest.item
                    && sameItems(items, latest.items);
        }

        private static boolean sameItems(Object[] before, Object[] after) {
            if (before == null || after == null) return before == after;
            if (before.length != after.length) return false;
            for (int i = 0; i < before.length; i++) {
                if (before[i] != after[i]) return false;
            }
            return true;
        }
    }
}
