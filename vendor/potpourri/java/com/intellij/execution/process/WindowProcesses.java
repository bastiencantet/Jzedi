package com.intellij.execution.process;

import com.intellij.openapi.Disposable;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** Owned by the same window application as the launching plugin. */
public final class WindowProcesses implements Disposable {
    private final Set<Process> children = new HashSet<>();
    private boolean closed;

    @FunctionalInterface
    public interface Launcher {
        Process start() throws IOException;
    }

    public Process launch(ProcessBuilder builder) throws IOException {
        return launch(builder::start);
    }

    public synchronized Process launch(Launcher launcher) throws IOException {
        if (closed) throw new IOException("Plugin window closed");
        var process = launcher.start();
        children.add(process);
        process.onExit().thenAccept(this::forget);
        return process;
    }

    private synchronized void forget(Process process) { children.remove(process); }

    public synchronized void dispose() {
        closed = true;
        for (var process : Set.copyOf(children)) {
            if (!process.isAlive()) continue;
            // A CLI can launch another executable which keeps its own sockets
            // and terminal descriptors after the parent exits.
            var handle = ProcessHandle.of(process.pid()).orElse(null);
            var descendants = handle == null ? java.util.List.<ProcessHandle>of() : handle.descendants().toList();
            process.destroyForcibly();
            descendants.forEach(ProcessHandle::destroyForcibly);
        }
        children.clear();
    }
}
