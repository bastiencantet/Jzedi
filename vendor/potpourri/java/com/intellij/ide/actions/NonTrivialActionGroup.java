package com.intellij.ide.actions;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.project.DumbAware;

/** Show the group only when it has a visible action in the current context. */
public class NonTrivialActionGroup extends DefaultActionGroup implements DumbAware {
    private static final ThreadLocal<java.util.Set<AnAction>> ACTIVE = ThreadLocal.withInitial(
        () -> java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));

    @Override public final ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override public void update(AnActionEvent event) {
        var active = ACTIVE.get();
        if (active.size() >= 32 || !active.add(this)) {
            event.getPresentation().setEnabledAndVisible(false);
            return;
        }
        try {
            boolean visible = false;
            for (var child : getChildren(event)) {
                if (child instanceof Separator) continue;
                var childEvent = event.forChild(child);
                child.update(childEvent);
                if (childEvent.getPresentation().isVisible()) {
                    visible = true;
                    break;
                }
            }
            event.getPresentation().setEnabledAndVisible(visible);
        } finally {
            active.remove(this);
            if (active.isEmpty()) ACTIVE.remove();
        }
    }
}
