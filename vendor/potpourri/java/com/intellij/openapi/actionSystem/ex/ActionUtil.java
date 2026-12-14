package com.intellij.openapi.actionSystem.ex;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ServiceActionExecution;
import com.intellij.openapi.util.Key;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.util.function.BooleanSupplier;
import javax.swing.Icon;
import javax.swing.SwingUtilities;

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
            var context = DataManager.getInstance().getDataContext(component);
            var event = AnActionEvent.createFromAnAction(action, input, place, context);
            action.update(event);
            if (performAction(action, event) == AnActionResult.PERFORMED && onPerformed != null)
                onPerformed.run();
        };
        if (SwingUtilities.isEventDispatchThread()) invoke.run();
        else ApplicationManager.getApplication().invokeLater(invoke);
    }
}
