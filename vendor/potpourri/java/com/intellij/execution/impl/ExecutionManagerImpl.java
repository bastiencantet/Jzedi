package com.intellij.execution.impl;

import com.intellij.execution.*;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.configurations.RunProfileState;
import com.intellij.execution.configurations.RuntimeConfigurationException;
import com.intellij.execution.configurations.RuntimeConfigurationWarning;
import com.intellij.execution.process.ProcessAdapter;
import com.intellij.execution.process.ProcessEvent;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.ExecutionEnvironmentBuilder;
import com.intellij.execution.runners.ProgramRunner;
import com.intellij.execution.ui.RunContentDescriptor;
import com.intellij.execution.ui.RunContentManager;
import com.intellij.execution.ui.RunContentWithExecutorListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.AccessToken;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlowKt;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;

public class ExecutionManagerImpl extends ExecutionManager implements Disposable {
    public static final Companion Companion = new Companion(null);
    private static final Logger LOG = Logger.getInstance(ExecutionManagerImpl.class);
    private static final Key<RunProfile> DELEGATED = Key.create("bridge.execution.delegated");
    private static final Key<Boolean> RERUN = Key.create("bridge.execution.rerun");
    private static final Key<Boolean> REPORT_RERUN = Key.create("bridge.execution.reportRerun");

    private final Project project;
    private final com.intellij.openapi.application.Application owner = ApplicationManager.getApplication();
    private final ClassLoader loader = potpourri.WindowPool.pluginCallerLoader();
    private static final class ExecutionData {
        final ThreadLocal<DataContext> current = new ThreadLocal<>();
    }
    private final Disposable listenerScope = Disposer.newDisposable("Execution lifecycle listeners");
    private final Map<RunContentDescriptor, ExecutionEnvironment> environments = new IdentityHashMap<>();
    private final Map<StartKey, MutableStateFlow<Boolean>> flows = new LinkedHashMap<>();
    private final Set<StartKey> starting = new LinkedHashSet<>();
    private final Set<ExecutionEnvironment> pending = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile boolean disposed;

    private record StartKey(String executor, String runner, String profile) {}

    public ExecutionManagerImpl(Project project, CoroutineScope scope) { this(project); }
    private ExecutionManagerImpl(Project project) {
        this.project = project;
        project.getMessageBus().connect(listenerScope).subscribe(RunContentManager.TOPIC, new RunContentWithExecutorListener() {
            @Override public void contentRemoved(RunContentDescriptor descriptor, Executor executor) {
                synchronized (environments) { environments.remove(descriptor); }
            }
        });
    }

    private static boolean owns(Project project) {
        var current = potpourri.WindowPool.currentWindowProject();
        return project != null && !project.isDisposed() && (current == null || current == project);
    }
    private boolean live() {
        return !disposed && !owner.isDisposed() && owns(project) && loader == potpourri.WindowPool.pluginCallerLoader();
    }
    private void checkOwner(ExecutionEnvironment environment) {
        if (!live() || environment.getProject() != project)
            throw new IllegalStateException("The execution belongs to another or closed project");
    }
    public static ExecutionManagerImpl getInstance(Project project) {
        if (!owns(project)) throw new IllegalStateException("The run project is closed or belongs to a different worker");
        return project.getService(ExecutionManagerImpl.class);
    }
    public static ExecutionManagerImpl getInstanceIfCreated(Project project) {
        return owns(project) ? ApplicationManager.projectServiceIfCreated(ExecutionManagerImpl.class, project) : null;
    }
    @Override public RunContentManager getContentManager() { return RunContentManager.getInstance(project); }

    private StartKey key(ExecutionEnvironment environment) {
        return new StartKey(environment.getExecutor().getId(), environment.getRunner().getRunnerId(), environment.getRunProfile().getName());
    }
    @Override public synchronized boolean isStarting(String executor, String runner, String profile) {
        return live() && (profile != null ? starting.contains(new StartKey(executor, runner, profile))
                : starting.stream().anyMatch(key -> Objects.equals(key.executor, executor) && Objects.equals(key.runner, runner)));
    }
    @Override public synchronized Flow<Boolean> isStartingFlow(String executor, String runner, String profile) {
        var key = new StartKey(executor, runner, profile);
        return flows.computeIfAbsent(key, entry -> StateFlowKt.MutableStateFlow(live() && starting.contains(entry)));
    }
    private synchronized boolean markStarting(ExecutionEnvironment environment) {
        var key = key(environment);
        if (!starting.add(key)) return false;
        pending.add(environment);
        var flow = flows.get(key);
        if (flow != null) flow.setValue(true);
        return true;
    }
    private synchronized boolean finishStarting(ExecutionEnvironment environment) {
        if (!pending.remove(environment)) return false;
        var key = key(environment);
        starting.remove(key);
        var flow = flows.get(key);
        if (flow != null) flow.setValue(false);
        return true;
    }

    private ExecutionListener event() { return project.getMessageBus().syncPublisher(EXECUTION_TOPIC); }

    @Override public void startRunProfile(RunProfileStarter starter, ExecutionEnvironment environment) {
        startRunProfile(environment, () -> {
            try { return starter.executeAsync(environment); }
            catch (ExecutionException error) { return Promises.rejectedPromise(error); }
        });
    }

    @Override public void startRunProfile(ExecutionEnvironment environment, Function0<? extends Promise<RunContentDescriptor>> starter) {
        checkOwner(environment);
        if (!markStarting(environment)) {
            var callback = environment.getCallback();
            if (callback != null) callback.processNotStarted(new ExecutionException("The run profile is already starting"));
            return;
        }
        try {
            event().processStartScheduled(environment.getExecutor().getId(), environment);
            owner.executeOnPooledThread(() -> {
                if (!live()) { finishStarting(environment); return; }
                executePreparationTasks(environment, null).onSuccess(ignored -> startPrepared(environment, starter))
                        .onError(error -> fail(environment, error));
            });
        } catch (RuntimeException | LinkageError failure) {
            fail(environment, failure);
            throw failure;
        }
    }

    private void startPrepared(ExecutionEnvironment environment, Function0<? extends Promise<RunContentDescriptor>> starter) {
        var executor = environment.getExecutor();
        if (!live() || Boolean.TRUE.equals(environment.getUserData(EXECUTION_SKIP_RUN))) {
            fail(environment, null);
            return;
        }
        try (var context = withLocalData(environment.getDataContext())) {
            event().processStarting(executor.getId(), environment);
            var result = Objects.requireNonNull(starter.invoke(), "The run profile did not return a promise");
            result.onSuccess(descriptor -> inOwner(() -> {
                if (descriptor == null) fail(environment, null);
                else showStarted(environment, descriptor);
            })).onError(error -> inOwner(() -> fail(environment, error)));
        } catch (RuntimeException | LinkageError error) { fail(environment, error); }
    }

    private AccessToken withLocalData(DataContext data) {
        var local = owner.getService(ExecutionData.class).current;
        var previous = local.get();
        local.set(data);
        return AccessToken.create(() -> {
            if (previous == null) local.remove();
            else local.set(previous);
        });
    }

    private void inOwner(Runnable operation) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try { thread.setContextClassLoader(loader); operation.run(); }
        finally { thread.setContextClassLoader(previous); }
    }

    private void showStarted(ExecutionEnvironment environment, RunContentDescriptor descriptor) {
        if (!live()) {
            if (descriptor.getProcessHandler() != null) descriptor.getProcessHandler().destroyProcess();
            Disposer.dispose(descriptor);
            finishStarting(environment);
            return;
        }
        try {
            owner.invokeAndWait(() -> {
                checkOwner(environment);
                var executor = environment.getExecutor();
                descriptor.setExecutionId(environment.getExecutionId());
                descriptor.setRunConfigurationName(environment.getRunProfile().getName());
                if (environment.getRunProfile() instanceof RunConfiguration configuration && configuration.getFactory() != null)
                    descriptor.setRunConfigurationTypeId(configuration.getType().getId());
                if (descriptor.getContentToolWindowId() == null)
                    descriptor.setContentToolWindowId(getContentManager().getToolWindowIdByEnvironment(environment));
                synchronized (environments) { environments.put(descriptor, environment); }
                if (environment.isHeadless() || descriptor.isHiddenContent())
                    getContentManager().registerRunContentDescriptor(descriptor);
                else getContentManager().showRunContent(executor, descriptor, getContentManager().getReuseContent(environment));
                var handler = descriptor.getProcessHandler();
                var callback = environment.getCallback();
                if (handler != null) trackProcess(environment, descriptor, handler, callback);
                else {
                    finishStarting(environment);
                    if (callback != null) callback.processStarted(descriptor);
                }
            });
        } catch (RuntimeException | LinkageError failure) {
            synchronized (environments) { environments.remove(descriptor); }
            try {
                var handler = descriptor.getProcessHandler();
                if (handler != null && !handler.isProcessTerminated()) handler.destroyProcess();
                if (live() && descriptor.getAttachedContent() != null)
                    getContentManager().removeRunContent(environment.getExecutor(), descriptor);
                else Disposer.dispose(descriptor);
            } finally { fail(environment, failure); }
        }
    }

    private void trackProcess(ExecutionEnvironment environment, RunContentDescriptor descriptor, ProcessHandler handler, ProgramRunner.Callback callback) {
        String executor = environment.getExecutor().getId();
        var reported = new AtomicBoolean();
        var observer = new ProcessAdapter() {
            @Override public void startNotified(ProcessEvent signal) { report(); }
            private void report() {
                if (!reported.compareAndSet(false, true)) return;
                finishStarting(environment);
                if (!live()) return;
                event().processStarted(executor, environment, handler);
                if (callback != null) callback.processStarted(descriptor);
            }
            @Override public void processWillTerminate(ProcessEvent signal, boolean destroyed) {
                if (live()) event().processTerminating(executor, environment, handler);
            }
            @Override public void processTerminated(ProcessEvent signal) {
                if (live()) event().processTerminated(executor, environment, handler, signal.getExitCode());
            }
        };
        handler.addProcessListener(observer);
        event().processStarting(executor, environment, handler);
        handler.startNotify();
        if (handler.isStartNotified() && reported.compareAndSet(false, true)) {
            finishStarting(environment);
            event().processStarted(executor, environment, handler);
            if (callback != null) callback.processStarted(descriptor);
            if (handler.isProcessTerminated()) event().processTerminated(executor, environment, handler, handler.getExitCode());
        } else if (handler.isProcessTerminated() && !reported.get()) fail(environment, null);
    }

    private void fail(ExecutionEnvironment environment, Throwable error) {
        if (!finishStarting(environment) || !live()) return;
        event().processNotStarted(environment.getExecutor().getId(), environment, error);
        var callback = environment.getCallback();
        if (callback != null) callback.processNotStarted(error);
        if (error != null) LOG.error("Run configuration " + environment.getRunProfile().getName() + ": " + error.getMessage(), error);
    }

    @Override public Promise<Object> executePreparationTasks(ExecutionEnvironment environment, RunProfileState state) {
        checkOwner(environment);
        try {
            if (!environment.getExecutor().isApplicable(project)) throw new ExecutionException("The executor is unavailable");
            if (environment.getRunProfile() instanceof RunConfiguration configuration) {
                if (!environment.getExecutionTarget().canRun(configuration)) throw new ExecutionException("Execution target is unavailable");
                try { configuration.checkConfiguration(); }
                catch (RuntimeConfigurationWarning warning) { LOG.warn(warning); }
            }
            for (var preparation : RunConfigurationBeforeRunProviderDelegate.EP_NAME.getExtensionList())
                preparation.beforeRun(environment);
            return Promises.resolvedPromise(null);
        } catch (ExecutionException | RuntimeConfigurationException | RuntimeException error) {
            return Promises.rejectedPromise(error);
        }
    }

    @Override public void compileAndRun(Runnable start, ExecutionEnvironment environment, Runnable onFailure) {
        executePreparationTasks(environment, null).onSuccess(ignored -> start.run()).onError(error -> {
            if (onFailure != null) onFailure.run();
        });
    }

    public final void executeConfiguration(ExecutionEnvironment environment, boolean showSettings, boolean assignNewId) {
        checkOwner(environment);
        if (assignNewId) environment.assignNewExecutionId();
        try (var context = withLocalData(environment.getDataContext())) {
            environment.getRunner().execute(environment);
        } catch (ExecutionException | RuntimeException failure) {
            var callback = environment.getCallback();
            if (callback != null) callback.processNotStarted(failure);
            LOG.error("Run configuration " + environment.getRunProfile().getName() + ": " + failure.getMessage(), failure);
        }
    }
    public static void executeConfiguration$default(ExecutionManagerImpl manager, ExecutionEnvironment environment,
            boolean showSettings, boolean assignNewId, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        manager.executeConfiguration(environment, (mask & 2) != 0 || showSettings, (mask & 4) != 0 || assignNewId);
    }

    @Override public void restartRunProfile(ExecutionEnvironment environment) {
        checkOwner(environment);
        var previous = environment.getContentToReuse();
        if (previous == null) previous = getContentManager().getReuseContent(environment);
        var handler = previous == null ? null : previous.getProcessHandler();
        environment.setContentToReuse(previous);
        restartAfter(handler, environment);
    }
    @Override public void restartRunProfile(Project project, Executor executor, ExecutionTarget target,
            RunnerAndConfigurationSettings settings, ProcessHandler current, Consumer<? super ExecutionEnvironment> configure) {
        if (project != this.project) throw new IllegalArgumentException("The run configuration belongs to a different project");
        var builder = ExecutionEnvironmentBuilder.createOrNull(executor, settings);
        if (builder == null) throw new IllegalStateException("No compatible runner for " + executor.getId());
        var environment = builder.target(target).contentToReuse(getContentManager().findContentDescriptor(executor, current)).build();
        if (configure != null) configure.accept(environment);
        restartAfter(current, environment);
    }
    private void restartAfter(ProcessHandler current, ExecutionEnvironment environment) {
        checkOwner(environment);
        var launched = new AtomicBoolean();
        Runnable next = () -> {
            if (launched.compareAndSet(false, true) && live()) owner.executeOnPooledThread(() -> {
                if (live()) executeConfiguration(environment, false, true);
            });
        };
        if (current == null || current.isProcessTerminated()) { next.run(); return; }
        current.addProcessListener(new ProcessAdapter() {
            @Override public void processTerminated(ProcessEvent event) { inOwner(next); }
        });
        if (current.isProcessTerminated()) next.run();
        else stopProcess(current);
    }

    @Override public ProcessHandler[] getRunningProcesses() {
        return live() ? getContentManager().getAllDescriptors().stream().map(RunContentDescriptor::getProcessHandler)
                .filter(handler -> handler != null && !handler.isProcessTerminated()).distinct().toArray(ProcessHandler[]::new) : new ProcessHandler[0];
    }
    @Override public List<RunContentDescriptor> getRunningDescriptors(Condition<? super RunnerAndConfigurationSettings> filter) {
        return getDescriptors(filter).stream().filter(ExecutionManagerImpl::isProcessRunning).toList();
    }
    public List<RunContentDescriptor> getDescriptors(Condition<? super RunnerAndConfigurationSettings> filter) {
        if (!live()) return List.of();
        var visible = getContentManager().getAllDescriptors();
        synchronized (environments) {
            return visible.stream().filter(descriptor -> {
                var environment = environments.get(descriptor);
                return filter == null || environment != null && environment.getRunnerAndConfigurationSettings() != null
                        && filter.value(environment.getRunnerAndConfigurationSettings());
            }).toList();
        }
    }
    @Override public Set<Executor> getExecutors(RunContentDescriptor descriptor) {
        return getExecutionEnvironments(descriptor).stream().map(ExecutionEnvironment::getExecutor)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public Set<RunnerAndConfigurationSettings> getConfigurations(RunContentDescriptor descriptor) {
        return getExecutionEnvironments(descriptor).stream().map(ExecutionEnvironment::getRunnerAndConfigurationSettings)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public Set<ExecutionEnvironment> getExecutionEnvironments(RunContentDescriptor descriptor) {
        if (!live()) return Set.of();
        synchronized (environments) {
            var environment = environments.get(descriptor);
            return environment == null ? Set.of() : Set.of(environment);
        }
    }

    public static boolean isProcessRunning(RunContentDescriptor descriptor) { return Companion.isProcessRunning(descriptor); }
    public static void stopProcess(RunContentDescriptor descriptor) { Companion.stopProcess(descriptor); }
    public static void stopProcess(ProcessHandler handler) { Companion.stopProcess(handler); }
    public static List<RunContentDescriptor> getAllDescriptors(Project project) { return Companion.getAllDescriptors(project); }
    public static void setDelegatedRunProfile(RunProfile profile, RunProfile delegation) { Companion.setDelegatedRunProfile(profile, delegation); }
    public static RunProfile getDelegatedRunProfile(RunProfile profile) { return Companion.getDelegatedRunProfile(profile); }
    public static DataContext getEnvironmentDataContext() { return Companion.getEnvironmentDataContext(); }

    @Override public void dispose() {
        disposed = true;
        Disposer.dispose(listenerScope);
        synchronized (this) {
            flows.values().forEach(flow -> flow.setValue(false));
            flows.clear();
            pending.clear();
            starting.clear();
        }
        synchronized (environments) { environments.clear(); }
    }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public Logger getLOG() { return LOG; }
        public ExecutionManagerImpl getInstance(Project project) { return ExecutionManagerImpl.getInstance(project); }
        public ExecutionManagerImpl getInstanceIfCreated(Project project) { return ExecutionManagerImpl.getInstanceIfCreated(project); }
        public Key<RunProfile> getDELEGATED_RUN_PROFILE_KEY$intellij_platform_execution_impl() { return DELEGATED; }
        public Key<Boolean> getTERMINATING_FOR_RERUN$intellij_platform_execution_impl() { return RERUN; }
        public Key<Boolean> getREPORT_NEXT_START_AS_RERUN$intellij_platform_execution_impl() { return REPORT_RERUN; }
        public boolean isProcessRunning(RunContentDescriptor descriptor) {
            var handler = descriptor == null ? null : descriptor.getProcessHandler();
            return handler != null && !handler.isProcessTerminated();
        }
        public void stopProcess(RunContentDescriptor descriptor) {
            if (descriptor != null) stopProcess(descriptor.getProcessHandler());
        }
        public void stopProcess(ProcessHandler handler) {
            if (handler == null || handler.isProcessTerminated()) return;
            if (handler.isProcessTerminating() && handler instanceof KillableProcess killable && killable.canKillProcess()) killable.killProcess();
            else if (handler.detachIsDefault()) handler.detachProcess();
            else handler.destroyProcess();
        }
        public List<RunContentDescriptor> getAllDescriptors(Project project) {
            var contents = RunContentManager.getInstanceIfCreated(project);
            return contents == null ? List.of() : contents.getAllDescriptors();
        }
        public void setDelegatedRunProfile(RunProfile profile, RunProfile delegation) {
            if (profile instanceof com.intellij.openapi.util.UserDataHolder holder) holder.putUserData(DELEGATED, delegation);
        }
        public RunProfile getDelegatedRunProfile(RunProfile profile) {
            return profile instanceof com.intellij.openapi.util.UserDataHolder holder ? holder.getUserData(DELEGATED) : null;
        }
        public DataContext getEnvironmentDataContext() {
            var local = ApplicationManager.getApplication().getServiceIfCreated(ExecutionData.class);
            return local == null ? null : local.current.get();
        }
    }
}
