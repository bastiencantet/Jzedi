package com.intellij.execution;

import com.intellij.execution.actions.StopProcessAction;
import com.intellij.execution.executors.DefaultRunExecutor;
import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.TextConsoleBuilderFactory;
import com.intellij.execution.process.ProcessAdapter;
import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.RunContentBuilder;
import com.intellij.execution.ui.ConsoleView;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunContentManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.search.GlobalSearchScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RunContentExecutor implements Disposable {
    private final Project project;
    private final ProcessHandler handler;
    private final List<Filter> filters = new ArrayList<>();
    private final Disposable listenerScope = Disposer.newDisposable("Run content completion");
    private String title = "Run";
    private String helpId;
    private ConsoleView console;
    private Runnable rerun;
    private Runnable stop;
    private Computable<Boolean> canStop;
    private Runnable completed;
    private boolean activate = true;
    private boolean focus;
    private RunContentDescriptor descriptor;
    private boolean disposed;

    public RunContentExecutor(Project project, ProcessHandler handler) {
        this.project = Objects.requireNonNull(project);
        this.handler = Objects.requireNonNull(handler);
    }
    public RunContentExecutor withFilter(Filter value) { filters.add(Objects.requireNonNull(value)); return this; }
    public RunContentExecutor withTitle(String value) { title = Objects.requireNonNull(value); return this; }
    public RunContentExecutor withRerun(Runnable value) { rerun = value; return this; }
    public RunContentExecutor withStop(Runnable stop, Computable<Boolean> enabled) { this.stop = stop; canStop = enabled; return this; }
    public RunContentExecutor withAfterCompletion(Runnable value) { completed = value; return this; }
    public RunContentExecutor withHelpId(String value) { helpId = value; return this; }
    public RunContentExecutor withActivateToolWindow(boolean value) { activate = value; return this; }
    public RunContentExecutor withFocusToolWindow(boolean value) { focus = value; return this; }
    public RunContentExecutor withConsole(ConsoleView value) { console = value; return this; }

    public void run() {
        var application = ApplicationManager.getApplication();
        application.invokeAndWait(() -> {
            if (disposed || project.isDisposed() || descriptor != null) throw new IllegalStateException("The run content is unavailable");
            var executor = DefaultRunExecutor.getRunExecutorInstance();
            if (console == null) console = TextConsoleBuilderFactory.getInstance().createBuilder(project).getConsole();
            for (var filter : filters) console.addMessageFilter(filter);
            console.setHelpId(helpId);
            var result = new DefaultExecutionResult(console, handler);
            if (rerun != null) result.setRestartActions(new AnAction("Rerun") {
                @Override public void actionPerformed(AnActionEvent event) { rerun.run(); }
            });
            var builder = new RunContentBuilder(result, project, GlobalSearchScope.allScope(project), "Run", executor.getId(), title);
            builder.addAction(new StopProcessAction("Stop", "Stop the current process", handler) {
                @Override public void actionPerformed(AnActionEvent event) {
                    if (stop == null) super.actionPerformed(event);
                    else if (canStop == null || Boolean.TRUE.equals(canStop.compute())) stop.run();
                }
                @Override public void update(AnActionEvent event) {
                    super.update(event);
                    if (canStop != null && !Boolean.TRUE.equals(canStop.compute())) event.getPresentation().setEnabled(false);
                }
            });
            if (rerun != null) builder.addAction(result.getRestartActions()[0]);
            descriptor = builder.showRunContent(null);
            descriptor.setActivateToolWindowWhenAdded(activate);
            descriptor.setAutoFocusContent(focus);
            var settled = new AtomicBoolean();
            Runnable completion = () -> {
                if (completed != null && settled.compareAndSet(false, true))
                    application.invokeLater(() -> { if (!disposed && !project.isDisposed()) completed.run(); });
            };
            handler.addProcessListener(new ProcessAdapter() {
                @Override public void processTerminated(ProcessEvent event) { completion.run(); }
            }, listenerScope);
            RunContentManager.getInstance(project).showRunContent(executor, descriptor);
            if (handler.isProcessTerminated()) completion.run();
            else handler.startNotify();
        });
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        Disposer.dispose(listenerScope);
        if (!handler.isProcessTerminated()) StopProcessAction.stopProcess(handler);
        if (descriptor != null && !project.isDisposed()) {
            var manager = RunContentManager.getInstanceIfCreated(project);
            if (manager != null) manager.removeRunContent(DefaultRunExecutor.getRunExecutorInstance(), descriptor);
        } else if (descriptor == null && console != null) Disposer.dispose(console);
    }
}
