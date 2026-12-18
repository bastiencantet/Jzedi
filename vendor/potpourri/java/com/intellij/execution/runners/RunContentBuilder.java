package com.intellij.execution.runners;

import com.intellij.execution.DefaultExecutionResult;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.ui.ConsoleView;
import com.intellij.execution.ui.ExecutionConsole;
import com.intellij.execution.ui.LocalRunnerLayoutUi;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunnerLayoutUi;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.content.Content;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Icon;
import javax.swing.JPanel;

public final class RunContentBuilder {
    public static final String RUN_TOOL_WINDOW_TOP_TOOLBAR_OLD_GROUP = "RunTab.TopToolbar.Old";
    public static final String RUN_TOOL_WINDOW_TOP_TOOLBAR_GROUP = "RunTab.TopToolbar";
    public static final String RUN_TOOL_WINDOW_TOP_TOOLBAR_MORE_GROUP = "RunTab.TopToolbar.More";

    private final ExecutionResult result;
    private final Project project;
    private final GlobalSearchScope scope;
    private final String defaultName;
    private final List<AnAction> actions = new ArrayList<>();
    private ExecutionEnvironment environment;

    public RunContentBuilder(ExecutionResult result, ExecutionEnvironment environment) {
        this(result, environment.getProject(), GlobalSearchScope.allScope(environment.getProject()), "Run",
                environment.getExecutor().getId(), environment.getRunProfile().getName());
        this.environment = environment;
    }
    public RunContentBuilder(ExecutionResult result, Project project, GlobalSearchScope scope, String runnerType, String executorId, String name) {
        this.result = Objects.requireNonNull(result);
        this.project = Objects.requireNonNull(project);
        this.scope = Objects.requireNonNull(scope);
        defaultName = Objects.requireNonNull(name);
    }

    public static ExecutionEnvironment fix(ExecutionEnvironment environment, ProgramRunner<?> runner) {
        return environment.getRunner() == runner ? environment : new ExecutionEnvironmentBuilder(environment).runner(runner).build();
    }
    public void addAction(AnAction action) { actions.add(Objects.requireNonNull(action)); }

    public RunContentDescriptor showRunContent(RunContentDescriptor reuse) {
        var profile = environment == null ? null : environment.getRunProfile();
        return showRunContent(reuse, defaultName, profile == null ? null : profile.getIcon(), profile);
    }
    public RunContentDescriptor showRunContent(RunContentDescriptor reuse, String name, Icon icon, RunProfile profile) {
        return build(name, icon, profile, false);
    }
    public RunContentDescriptor buildHiddenDescriptor(RunContentDescriptor reuse) {
        var profile = environment == null ? null : environment.getRunProfile();
        return build(defaultName, profile == null ? null : profile.getIcon(), profile, true);
    }
    public GlobalSearchScope getSearchScope() { return scope; }

    RunContentDescriptor build(String name, Icon icon, RunProfile profile, boolean hidden) {
        var reference = new AtomicReference<RunContentDescriptor>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            var console = result.getExecutionConsole();
            var handler = result.getProcessHandler();
            if (console instanceof ConsoleView view && handler != null) view.attachToProcess(handler);
            var layout = new LocalRunnerLayoutUi(project);
            var descriptor = new RunContentDescriptor(console, handler, name, icon, layout,
                    result instanceof DefaultExecutionResult execution ? execution.getRestartActions() : AnAction.EMPTY_ARRAY) {
                @Override public boolean isHiddenContent() { return hidden; }
            };
            try {
                var content = console == null
                        ? layout.addContent(layout.createContent(ExecutionConsole.CONSOLE_CONTENT_ID, new JPanel(), "Console", null, null))
                        : buildConsoleUiDefault(layout, console);
                var toolbar = new ArrayList<>(actions);
                toolbar.addAll(Arrays.asList(result.getActions()));
                if (console instanceof ConsoleView view) toolbar.addAll(Arrays.asList(view.createConsoleActions()));
                if (!toolbar.isEmpty()) content.setActions(new DefaultActionGroup(toolbar),
                        RUN_TOOL_WINDOW_TOP_TOOLBAR_GROUP, content.getComponent());
                if (profile != null) descriptor.setRunConfigurationName(profile.getName());
                if (environment != null) descriptor.setExecutionId(environment.getExecutionId());
                reference.set(descriptor);
            } catch (RuntimeException | Error failure) {
                descriptor.dispose();
                throw failure;
            }
        });
        return reference.get();
    }

    public static Content buildConsoleUiDefault(RunnerLayoutUi layout, ExecutionConsole console) {
        var content = layout.createContent(ExecutionConsole.CONSOLE_CONTENT_ID, console.getComponent(), "Console", null,
                console.getPreferredFocusableComponent());
        content.setShouldDisposeContent(false);
        addAdditionalConsoleEditorActions(console, content);
        return layout.addContent(content);
    }

    public static void addAdditionalConsoleEditorActions(ExecutionConsole console, Content content) {
        if (console instanceof ConsoleView view) {
            var actions = view.createConsoleActions();
            if (actions.length > 0) content.setActions(new DefaultActionGroup(actions),
                    RUN_TOOL_WINDOW_TOP_TOOLBAR_GROUP, content.getComponent());
        }
    }
}
