package com.intellij.openapi.actionSystem;

import com.intellij.util.containers.JBIterable;
import java.util.ArrayList;
import java.util.List;

public final class ActionGroupUtil {
    private ActionGroupUtil() {}

    public static JBIterable<AnAction> getActiveActions(ActionGroup group, AnActionEvent event) {
        var actions = new ArrayList<AnAction>();
        int[] remaining = {512};
        for (AnAction child : group.getChildren(event)) append(child, event, actions, 1, remaining);
        return JBIterable.from(actions);
    }

    private static void append(AnAction action, AnActionEvent parent, List<AnAction> actions,
                               int depth, int[] remaining) {
        if (depth > 32 || --remaining[0] < 0) throw new IllegalStateException("Action group expansion limit reached");
        if (action instanceof Separator) return;
        var event = parent.forChild(action);
        try {
            action.update(event);
        } catch (LinkageError unavailable) {
            // The toolbar reports the unavailable entry when it renders the group.
            return;
        }
        if (!event.getPresentation().isEnabledAndVisible()) return;
        if (action instanceof ActionGroup group) {
            for (var child : group.getChildren(event)) append(child, event, actions, depth + 1, remaining);
        } else {
            actions.add(action);
        }
    }
}
