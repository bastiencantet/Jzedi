package com.intellij.execution.process;

import com.intellij.openapi.Disposable;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** Owned by the same window application as the launching plugin. */
public final class WindowProcesses implements Disposable {
    private final Set<Process> children = new HashSet<>();
    private boolean closed;

    public synchronized Process launch(ProcessBuilder builder) throws IOException {
        if (closed) throw new IOException("Plugin window closed");
        var process = builder.start();
        children.add(process);
        process.onExit().thenAccept(this::forget);
        return process;
    }

    private synchronized void forget(Process process) { children.remove(process); }

    public synchronized void dispose() {
        closed = true;
        for (var process : Set.copyOf(children)) {
            if (process.isAlive()) process.destroyForcibly();
        }
        children.clear();
    }
}
