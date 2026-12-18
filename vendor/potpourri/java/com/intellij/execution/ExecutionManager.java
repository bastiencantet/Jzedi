package com.intellij.execution;

import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.impl.ExecutionManagerImpl;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunContentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Key;
import com.intellij.util.ThrowableConvertor;
import com.intellij.util.messages.Topic;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlinx.coroutines.flow.Flow;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;

public abstract class ExecutionManager {
    public static final Companion Companion = new Companion(null);
    public static final Key<Object> EXECUTION_SESSION_ID_KEY = Key.create("EXECUTION_SESSION_ID");
    public static final Key<Boolean> EXECUTION_SKIP_RUN = Key.create("EXECUTION_SKIP_RUN");
    public static final Topic<ExecutionListener> EXECUTION_TOPIC =
            Topic.create("Execution lifecycle", ExecutionListener.class, Topic.BroadcastDirection.NONE);

    public static ExecutionManager getInstance(Project project) { return Companion.getInstance(project); }
    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public ExecutionManager getInstance(Project project) { return ExecutionManagerImpl.getInstance(project); }
    }

    public abstract RunContentManager getContentManager();
    public abstract void compileAndRun(Runnable start, ExecutionEnvironment environment, Runnable onFailure);
    public abstract ProcessHandler[] getRunningProcesses();
    public abstract void startRunProfile(RunProfileStarter starter, ExecutionEnvironment environment);
    public abstract void startRunProfile(ExecutionEnvironment environment, Function0<? extends Promise<RunContentDescriptor>> starter);

    public final void startRunProfile(ExecutionEnvironment environment,
            ThrowableConvertor<RunProfileState, RunContentDescriptor, ExecutionException> convertor) throws ExecutionException {
        startRunProfile(environment, environment.getState(), convertor);
    }
    public final void startRunProfile(ExecutionEnvironment environment, RunProfileState state,
            ThrowableConvertor<RunProfileState, RunContentDescriptor, ExecutionException> convertor) {
        startRunProfile(environment, () -> {
            try { return Promises.resolvedPromise(convertor.convert(state)); }
            catch (ExecutionException failure) { return Promises.rejectedPromise(failure); }
        });
    }
    public final void startRunProfileWithPromise(ExecutionEnvironment environment, RunProfileState state,
            ThrowableConvertor<RunProfileState, Promise<RunContentDescriptor>, ExecutionException> convertor) throws ExecutionException {
        startRunProfile(environment, () -> {
            try { return convertor.convert(state); }
            catch (ExecutionException failure) { return Promises.rejectedPromise(failure); }
        });
    }
    public final void startRunProfile(RunProfileStarter starter, RunProfileState state, ExecutionEnvironment environment) {
        startRunProfile(environment, state, value -> starter.execute(value, environment));
    }

    public final void restartRunProfile(Project project, Executor executor, ExecutionTarget target,
            RunnerAndConfigurationSettings settings, ProcessHandler current) {
        restartRunProfile(project, executor, target, settings, current, null);
    }
    public abstract void restartRunProfile(Project project, Executor executor, ExecutionTarget target,
            RunnerAndConfigurationSettings settings, ProcessHandler current, Consumer<? super ExecutionEnvironment> configure);
    public abstract void restartRunProfile(ExecutionEnvironment environment);

    public final boolean isStarting(ExecutionEnvironment environment) {
        return isStarting(environment.getExecutor().getId(), environment.getRunner().getRunnerId(), environment.getRunProfile().getName());
    }
    public final Flow<Boolean> isStartingFlow(ExecutionEnvironment environment) {
        return isStartingFlow(environment.getExecutor().getId(), environment.getRunner().getRunnerId(), environment.getRunProfile().getName());
    }
    public abstract boolean isStarting(String executorId, String runnerId, String profileId);
    public abstract Flow<Boolean> isStartingFlow(String executorId, String runnerId, String profileId);
    public abstract Promise<Object> executePreparationTasks(ExecutionEnvironment environment, RunProfileState state);
    public abstract List<RunContentDescriptor> getRunningDescriptors(Condition<? super RunnerAndConfigurationSettings> filter);
    public abstract Set<Executor> getExecutors(RunContentDescriptor descriptor);
}
