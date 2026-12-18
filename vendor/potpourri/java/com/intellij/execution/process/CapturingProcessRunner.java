package com.intellij.execution.process;

import com.intellij.openapi.progress.ProgressIndicator;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

public class CapturingProcessRunner {
    private final ProcessHandler handler;
    private final ProcessOutput output = new ProcessOutput();

    public CapturingProcessRunner(BaseProcessHandler<?> handler) { this((ProcessHandler)handler); }
    public CapturingProcessRunner(ProcessHandler handler) { this(handler, CapturingProcessAdapter::new); }
    public CapturingProcessRunner(BaseProcessHandler<?> handler, Function<? super ProcessOutput, ? extends ProcessListener> adapter) {
        this((ProcessHandler)handler, adapter);
    }
    public CapturingProcessRunner(ProcessHandler handler, Function<? super ProcessOutput, ? extends ProcessListener> adapter) {
        this.handler = Objects.requireNonNull(handler);
        handler.addProcessListener(Objects.requireNonNull(adapter.apply(output)));
    }

    public final ProcessOutput runProcess() { return runProcess(null, 0, true); }
    public ProcessOutput runProcess(int timeout) { return runProcess(timeout, true); }
    public ProcessOutput runProcess(int timeout, boolean destroyOnTimeout) { return runProcess(null, timeout, destroyOnTimeout); }
    public ProcessOutput runProcess(ProgressIndicator indicator) { return runProcess(indicator, 0); }
    public ProcessOutput runProcess(ProgressIndicator indicator, int timeout) { return runProcess(indicator, timeout, true); }

    public synchronized ProcessOutput runProcess(ProgressIndicator indicator, int timeout, boolean destroyOnTimeout) {
        if (timeout < 0) throw new IllegalArgumentException("The timeout cannot be negative");
        boolean timedOut = false;
        boolean cancelled = stopped(indicator);
        if (!cancelled) handler.startNotify();
        long started = System.nanoTime();
        long duration = TimeUnit.MILLISECONDS.toNanos(timeout);
        while (!cancelled && !handler.isProcessTerminated()) {
            long remaining = duration - (System.nanoTime() - started);
            if (timeout != 0 && remaining <= 0) { timedOut = true; break; }
            long wait = timeout == 0 ? 50 : Math.max(1, Math.min(50, TimeUnit.NANOSECONDS.toMillis(remaining)));
            if (handler.waitFor(wait)) break;
            cancelled = stopped(indicator);
        }
        if (!handler.isProcessTerminated() && (cancelled || timedOut && destroyOnTimeout)) {
            destroyProcess();
            if (!(indicator != null && indicator.isCanceled()) && !Thread.currentThread().isInterrupted())
                handler.waitFor(250);
        }
        Integer exit = handler.getExitCode();
        var result = new ProcessOutput();
        result.appendStdout(output.getStdout());
        result.appendStderr(output.getStderr());
        if (exit != null) result.setExitCode(exit);
        if (timedOut) result.setTimeout();
        if (cancelled) result.setCancelled();
        return result;
    }

    private static boolean stopped(ProgressIndicator indicator) {
        return Thread.currentThread().isInterrupted() || indicator != null && indicator.isCanceled();
    }
    public void destroyProcess() { handler.destroyProcess(); }
}
