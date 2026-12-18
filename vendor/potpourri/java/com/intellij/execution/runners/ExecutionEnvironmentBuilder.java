package com.intellij.execution.runners;

import com.intellij.execution.DefaultExecutionTarget;
import com.intellij.execution.ExecutionException;
import com.intellij.execution.ExecutionTarget;
import com.intellij.execution.Executor;
import com.intellij.execution.RunnerAndConfigurationSettings;
import com.intellij.execution.configurations.ConfigurationPerRunnerSettings;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunnerSettings;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.project.Project;
import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;

public final class ExecutionEnvironmentBuilder {
    public static final Companion Companion = new Companion(null);

    private final Project project;
    private Executor executor;
    private ExecutionTarget target = DefaultExecutionTarget.INSTANCE;
    private RunnerAndConfigurationSettings settings;
    private RunnerSettings runnerSettings;
    private ConfigurationPerRunnerSettings configurationSettings;
    private RunContentDescriptor reuse;
    private RunProfile profile;
    private ProgramRunner<?> runner;
    private ProgramRunner.Callback callback;
    private DataContext dataContext;
    private Long executionId;
    private String modulePath;
    private boolean headless;
    private boolean currentFile;
    private boolean autoTriggered;

    public ExecutionEnvironmentBuilder(Project project, Executor executor) {
        this.project = Objects.requireNonNull(project);
        this.executor = Objects.requireNonNull(executor);
    }
    public ExecutionEnvironmentBuilder(ExecutionEnvironment source) {
        this(source.getProject(), source.getExecutor());
        target = source.getExecutionTarget();
        settings = source.getRunnerAndConfigurationSettings();
        runnerSettings = source.getRunnerSettings();
        configurationSettings = source.getConfigurationSettings();
        reuse = source.getContentToReuse();
        profile = source.getRunProfile();
        runner = source.getRunner();
        callback = source.getCallback();
        dataContext = source.getDataContext();
        executionId = source.getExecutionId();
        modulePath = source.getModulePath();
        headless = source.isHeadless();
        currentFile = source.isRunningCurrentFile();
        autoTriggered = source.isAutoTriggered();
    }
    public ExecutionEnvironmentBuilder target(ExecutionTarget value) { target = Objects.requireNonNull(value); return this; }
    public ExecutionEnvironmentBuilder activeTarget() { return target(DefaultExecutionTarget.INSTANCE); }
    public ExecutionEnvironmentBuilder runnerAndSettings(ProgramRunner<?> value, RunnerAndConfigurationSettings settings) {
        this.runner = Objects.requireNonNull(value);
        this.settings = Objects.requireNonNull(settings);
        return runProfile(settings.getConfiguration());
    }
    public ExecutionEnvironmentBuilder runnerSettings(RunnerSettings value) { runnerSettings = value; return this; }
    public ExecutionEnvironmentBuilder contentToReuse(RunContentDescriptor value) { reuse = value; return this; }
    public ExecutionEnvironmentBuilder runProfile(RunProfile value) { profile = Objects.requireNonNull(value); return this; }
    public ExecutionEnvironmentBuilder runner(ProgramRunner<?> value) { runner = Objects.requireNonNull(value); return this; }
    public ExecutionEnvironmentBuilder dataContext(DataContext value) { dataContext = value; return this; }
    public ExecutionEnvironmentBuilder executor(Executor value) { executor = Objects.requireNonNull(value); return this; }
    public ExecutionEnvironmentBuilder executionId(long value) { executionId = value; return this; }
    public ExecutionEnvironmentBuilder modulePath(String value) { modulePath = value; return this; }
    public ExecutionEnvironment build() { return build(callback); }
    public ExecutionEnvironment build(ProgramRunner.Callback value) {
        if (project.isDisposed()) throw new IllegalStateException("The run project is closed");
        if (profile == null) throw new IllegalStateException("No run profile was configured");
        if (profile instanceof RunConfiguration configuration && configuration.getProject() != project)
            throw new IllegalStateException("The run configuration belongs to a different project");
        var selected = runner == null ? ProgramRunner.getRunner(executor.getId(), profile) : runner;
        if (selected == null || !selected.canRun(executor.getId(), profile))
            throw new IllegalStateException("No compatible runner for " + executor.getId());
        var result = new ExecutionEnvironment(executor, selected, settings, project, profile, target,
                runnerSettings, configurationSettings, modulePath);
        if (executionId != null) result.setExecutionId(executionId);
        if (headless) result.setHeadless();
        result.setRunningCurrentFile(currentFile);
        result.setAutoTriggered(autoTriggered);
        result.setDataContext(dataContext);
        result.setContentToReuse(reuse);
        result.setCallback(value);
        return result;
    }
    public static ExecutionEnvironment build$default(ExecutionEnvironmentBuilder builder, ProgramRunner.Callback callback, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return (mask & 1) == 0 ? builder.build(callback) : builder.build();
    }
    public void buildAndExecute() throws ExecutionException {
        var environment = build();
        environment.getRunner().execute(environment);
    }

    public static ExecutionEnvironmentBuilder create(Project project, Executor executor, RunProfile profile) throws ExecutionException {
        return Companion.create(project, executor, profile);
    }
    public static ExecutionEnvironmentBuilder create(Executor executor, RunnerAndConfigurationSettings settings) throws ExecutionException {
        return Companion.create(executor, settings);
    }
    public static ExecutionEnvironmentBuilder create(Executor executor, RunConfiguration configuration) {
        return Companion.create(executor, configuration);
    }
    public static ExecutionEnvironmentBuilder createOrNull(Project project, Executor executor, RunProfile profile) {
        return Companion.createOrNull(project, executor, profile);
    }
    public static ExecutionEnvironmentBuilder createOrNull(Executor executor, RunnerAndConfigurationSettings settings) {
        return Companion.createOrNull(executor, settings);
    }
    public static ExecutionEnvironmentBuilder createOrNull(Executor executor, RunConfiguration configuration) {
        return Companion.createOrNull(executor, configuration);
    }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public ExecutionEnvironmentBuilder create(Project project, Executor executor, RunProfile profile) throws ExecutionException {
            var builder = createOrNull(project, executor, profile);
            if (builder == null) throw new ExecutionException("No compatible runner for " + executor.getId());
            return builder;
        }
        public ExecutionEnvironmentBuilder create(Executor executor, RunnerAndConfigurationSettings settings) throws ExecutionException {
            var builder = createOrNull(executor, settings);
            if (builder == null) throw new ExecutionException("No compatible runner for " + executor.getId());
            return builder;
        }
        public ExecutionEnvironmentBuilder create(Executor executor, RunConfiguration configuration) {
            var builder = createOrNull(executor, configuration);
            if (builder == null) throw new IllegalStateException("No compatible runner for " + executor.getId());
            return builder;
        }
        public ExecutionEnvironmentBuilder createOrNull(Project project, Executor executor, RunProfile profile) {
            var current = potpourri.WindowPool.currentWindowProject();
            if (project.isDisposed() || current != null && current != project || !executor.isApplicable(project)) return null;
            var runner = ProgramRunner.getRunner(executor.getId(), profile);
            return runner == null ? null : new ExecutionEnvironmentBuilder(project, executor).runProfile(profile).runner(runner);
        }
        public ExecutionEnvironmentBuilder createOrNull(Executor executor, RunnerAndConfigurationSettings settings) {
            var configuration = settings.getConfiguration();
            var builder = createOrNull(configuration.getProject(), executor, configuration);
            return builder == null ? null : builder.runnerAndSettings(builder.runner, settings);
        }
        public ExecutionEnvironmentBuilder createOrNull(Executor executor, RunConfiguration configuration) {
            return createOrNull(configuration.getProject(), executor, configuration);
        }
    }
}
