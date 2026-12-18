package com.intellij.execution.process;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.text.MessageFormat;

public final class ProcessTerminatedListener extends ProcessAdapter {
    private static final Key<ProcessTerminatedListener> INSTALLED = Key.create("bridge.process.terminationMessage");
    private final String format;

    private ProcessTerminatedListener(String format) { this.format = format; }

    public static void attach(ProcessHandler handler) { attach(handler, null); }
    public static void attach(ProcessHandler handler, Project project) {
        attach(handler, project, "Process finished with exit code {0}");
    }
    public static void attach(ProcessHandler handler, Project project, String format) {
        if (project != null && project.isDisposed()) return;
        synchronized (handler) {
            if (handler.isProcessTerminated() || handler.getUserData(INSTALLED) != null) return;
            var listener = new ProcessTerminatedListener(format);
            handler.putUserData(INSTALLED, listener);
            handler.addProcessListener(listener);
        }
    }

    @Override public void processTerminated(ProcessEvent event) {
        var handler = event.getProcessHandler();
        handler.putUserData(INSTALLED, null);
        handler.notifyTextAvailable("\n" + MessageFormat.format(format, stringifyExitCode(event.getExitCode())) + "\n",
                ProcessOutputTypes.SYSTEM);
    }

    public static String stringifyExitCode(int code) { return Integer.toString(code); }
}
