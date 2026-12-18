package com.intellij.openapi.actionSystem;

import com.intellij.ide.DataManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.openapi.wm.IdeFocusManager;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Queued actions belong to their worker and are rejected if it closes before delivery. */
final class WorkerActionQueue implements Disposable {
    private final Application owner = ApplicationManager.getApplication();
    private final Set<ActionCallback> requests = new LinkedHashSet<>();
    private boolean closed;

    ActionCallback execute(AnAction action, InputEvent input, Component component, String place, boolean now) {
        var outcome = new ActionCallback();
        synchronized (requests) {
            if (closed || owner.isDisposed()) return ActionCallback.REJECTED;
            requests.add(outcome);
        }
        outcome.doWhenProcessed(() -> { synchronized (requests) { requests.remove(outcome); } });
        var context = component == null ? DataManager.getInstance().getDataContext()
                : DataManager.getInstance().getDataContext(component);
        Runnable run = () -> {
            if (outcome.isProcessed()) return;
            try {
                var event = AnActionEvent.createFromAnAction(action, input, place == null ? "unknown" : place, context);
                IdeFocusManager.getGlobalInstance().runOnOwnContext(context, () -> {
                    action.update(event);
                    var project = event.getProject();
                    if (!event.getPresentation().isEnabledAndVisible() || (project != null && project.isDisposed())
                            || owner.isDisposed() || outcome.isProcessed()) {
                        outcome.setRejected();
                        return;
                    }
                    action.actionPerformed(event);
                    outcome.setDone();
                });
                if (!outcome.isProcessed()) outcome.setRejected();
            } catch (RuntimeException | Error failure) {
                outcome.reject(failure.getMessage());
                throw failure;
            }
        };
        if (now) run.run();
        else owner.invokeLater(run);
        return outcome;
    }

    @Override public void dispose() {
        List<ActionCallback> pending;
        synchronized (requests) {
            closed = true;
            pending = List.copyOf(requests);
            requests.clear();
        }
        pending.forEach(ActionCallback::setRejected);
    }
}
