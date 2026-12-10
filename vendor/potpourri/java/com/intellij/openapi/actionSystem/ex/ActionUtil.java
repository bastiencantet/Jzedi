package com.intellij.openapi.actionSystem.ex;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Key;
import java.awt.Component;
import java.awt.event.InputEvent;
import javax.swing.Icon;
import javax.swing.SwingUtilities;

public final class ActionUtil {
    public static final Key<Boolean> HIDE_DROPDOWN_ICON = Key.create("hideDropdownIcon");
    public static final Key<Boolean> SUPPRESS_SUBMENU = Key.create("suppressSubmenu");
    public static final Key<Boolean> SHOW_ICON_IN_MAIN_MENU = Key.create("showIconInMainMenu");
    public static final Key<String> SECONDARY_TEXT = Key.create("secondaryText");
    public static final Key<Icon> SECONDARY_ICON = Key.create("secondaryIcon");
    public static final Key<String> POPUP_AD_TEXT = Key.create("popupAdText");

    private ActionUtil() {}

    public static AnActionResult performAction(AnAction action, AnActionEvent event) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Actions require the Swing dispatch thread");
        if (!event.getPresentation().isEnabledAndVisible()) return AnActionResult.IGNORED;
        action.actionPerformed(event);
        return AnActionResult.PERFORMED;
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
