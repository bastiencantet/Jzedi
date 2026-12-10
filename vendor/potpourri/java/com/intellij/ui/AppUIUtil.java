package com.intellij.ui;

import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.EdtExecutorService;
import javax.swing.SwingUtilities;

public final class AppUIUtil {
    private AppUIUtil() {}

    public static void invokeOnEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else EdtExecutorService.getInstance().execute(action);
    }

    public static void invokeLaterIfProjectAlive(Project project, Runnable action) {
        EdtExecutorService.getInstance().execute(() -> {
            if (!project.isDisposed()) action.run();
        });
    }
}
