package com.intellij.execution.configurations;

import com.intellij.execution.process.LocalPtyOptions;
import com.intellij.execution.process.WindowProcesses;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.Map;
import java.util.Objects;

/** Starts a terminal-backed process through the optional native runtime. */
public class PtyCommandLine extends GeneralCommandLine {
    private LocalPtyOptions options = LocalPtyOptions.DEFAULT;

    public PtyCommandLine() {}
    public PtyCommandLine(String... command) { super(command); }
    public PtyCommandLine(java.util.List<String> command) { super(command); }

    public PtyCommandLine withConsoleMode(boolean enabled) {
        return withOptions(options.builder().consoleMode(enabled).build());
    }

    public PtyCommandLine withInitialRows(int rows) {
        return withOptions(options.builder().initialRows(rows).build());
    }

    public PtyCommandLine withInitialColumns(int columns) {
        return withOptions(options.builder().initialColumns(columns).build());
    }

    public PtyCommandLine withOptions(LocalPtyOptions value) {
        options = Objects.requireNonNull(value);
        return this;
    }

    public LocalPtyOptions getOptions() { return options; }

    @Override protected Process startProcess(ProcessBuilder builder, WindowProcesses owner) throws IOException {
        if (!Boolean.getBoolean("potpourri.pty.enabled"))
            throw new IOException("Terminal processes require the optional native runtime");
        if (builder.redirectInput() != ProcessBuilder.Redirect.PIPE)
            throw new IOException("Redirected input files are unavailable for terminal processes");
        return owner.launch(() -> startTerminal(builder));
    }

    private Process startTerminal(ProcessBuilder command) throws IOException {
        try {
            var runtime = Class.forName("com.pty4j.PtyProcessBuilder", true,
                Thread.currentThread().getContextClassLoader());
            var terminal = runtime.getConstructor(String[].class)
                .newInstance((Object) command.command().toArray(String[]::new));
            runtime.getMethod("setEnvironment", Map.class).invoke(terminal, command.environment());
            if (command.directory() != null)
                runtime.getMethod("setDirectory", String.class).invoke(terminal, command.directory().getPath());
            runtime.getMethod("setConsole", boolean.class).invoke(terminal, options.getConsoleMode());
            runtime.getMethod("setCygwin", boolean.class).invoke(terminal, options.getUseCygwinLaunch());
            runtime.getMethod("setUseWinConPty", boolean.class).invoke(terminal, options.getUseWinConPty());
            if (options.getInitialColumns() > 0)
                runtime.getMethod("setInitialColumns", Integer.class).invoke(terminal, options.getInitialColumns());
            if (options.getInitialRows() > 0)
                runtime.getMethod("setInitialRows", Integer.class).invoke(terminal, options.getInitialRows());
            return (Process) runtime.getMethod("start").invoke(terminal);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof IOException io) throw io;
            throw new IOException("Could not initialize the terminal runtime", failure.getCause());
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IOException("Install the compatible terminal runtime", failure);
        }
    }
}
