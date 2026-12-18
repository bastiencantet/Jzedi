package com.intellij.platform.rpc;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.progress.Cancellation;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.platform.project.ProjectId;
import com.intellij.platform.project.ProjectIdKt;
import com.intellij.platform.rpc.backend.RemoteApiProvider;
import fleet.rpc.RemoteApi;
import fleet.rpc.RemoteApiDescriptor;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.WildcardType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.StateFlow;
import potpourri.WindowPool;

/** Resolves active backend declarations within the calling window. */
public interface RemoteApiProviderService extends Disposable {
    Companion Companion = new Companion();
    String PROVIDER_POINT = "com.intellij.platform.rpc.backend.remoteApiProvider";

    Object resolve(RemoteApiDescriptor<?> descriptor, Continuation<?> continuation);
    Capability capability(Project project, Set<String> declaredProviders);
    long readLocalState(Project project, RemoteApiDescriptor<?> descriptor, Class<? extends RemoteApi<?>> contract,
                        String expectedAbi, Method getter, ToLongFunction<Object> snapshot);
    StateObservation observeLocalState(Project project, RemoteApiDescriptor<?> descriptor,
                                       Class<? extends RemoteApi<?>> contract, String expectedAbi,
                                       Method getter, ToLongFunction<Object> snapshot);
    EventObservation observeLocalEvents(ProjectId id, RemoteApiDescriptor<?> descriptor,
                                        Class<? extends RemoteApi<?>> contract, String expectedAbi, Method getter);

    public record Contract(String provider, String descriptor, String api, String abi, boolean resolved) {}
    public record Capability(List<Contract> contracts, boolean incomplete) {}

    public enum ProjectEventWireBlocker {
        FLEET_SIGNATURE_UNAVAILABLE, FLEET_DESCRIPTOR_UNAVAILABLE, PROJECT_ID_CODEC_UNAVAILABLE,
        PAIRED_TRANSPORT_UNATTESTED
    }

    /**
     * Inspect only the host ABI needed by a generated project event signature. This
     * does not invoke a descriptor, construct a serializer, or attest a transport.
     */
    public static List<ProjectEventWireBlocker> projectEventWireBlockers() {
        var blockers = new ArrayList<ProjectEventWireBlocker>(4);
        var loader = RemoteApiDescriptor.class.getClassLoader();
        Class<?> signature = null;
        try {
            signature = Class.forName("fleet.rpc.RpcSignature", false, loader);
            var parameter = Class.forName("fleet.rpc.ParameterDescriptor", false, loader);
            var parameters = java.lang.reflect.Array.newInstance(parameter, 0).getClass();
            var kind = Class.forName("fleet.rpc.RemoteKind", false, loader);
            signature.getConstructor(String.class, parameters, kind);
        } catch (ReflectiveOperationException | LinkageError missing) {
            blockers.add(ProjectEventWireBlocker.FLEET_SIGNATURE_UNAVAILABLE);
        }
        try {
            var method = RemoteApiDescriptor.class.getMethod("getSignature", String.class);
            if (signature == null || Modifier.isStatic(method.getModifiers()) || method.getReturnType() != signature)
                blockers.add(ProjectEventWireBlocker.FLEET_DESCRIPTOR_UNAVAILABLE);
        } catch (ReflectiveOperationException | LinkageError missing) {
            blockers.add(ProjectEventWireBlocker.FLEET_DESCRIPTOR_UNAVAILABLE);
        }
        try {
            var uid = Class.forName("fleet.util.UID", false, ProjectId.class.getClassLoader());
            ProjectId.class.getConstructor(uid);
            var companion = ProjectId.class.getField("Companion");
            var companionType = Class.forName(ProjectId.class.getName() + "$Companion", false,
                                               ProjectId.class.getClassLoader());
            var serializer = Class.forName("kotlinx.serialization.KSerializer", false,
                                           ProjectId.class.getClassLoader());
            var method = companionType.getMethod("serializer");
            if (!Modifier.isStatic(companion.getModifiers()) || companion.getType() != companionType
                    || Modifier.isStatic(method.getModifiers()) || method.getReturnType() != serializer)
                blockers.add(ProjectEventWireBlocker.PROJECT_ID_CODEC_UNAVAILABLE);
        } catch (ReflectiveOperationException | LinkageError missing) {
            blockers.add(ProjectEventWireBlocker.PROJECT_ID_CODEC_UNAVAILABLE);
        }
        blockers.add(ProjectEventWireBlocker.PAIRED_TRANSPORT_UNATTESTED);
        return List.copyOf(blockers);
    }

    public static final class Companion {
        public Object resolve(RemoteApiDescriptor<?> descriptor, Continuation<?> continuation) {
            var owner = WindowPool.callerWindowOwner();
            var descriptorLoader = descriptor.getClass().getClassLoader();
            var descriptorOwner = WindowPool.windowOwnerOf(descriptorLoader);
            if (descriptorOwner != null && descriptorOwner != owner)
                throw new IllegalStateException("RPC descriptor belongs to another window");
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                // A shared descriptor may be defined by the host. Its defining loader
                // provides the ABI, while the caller owns the extension point and instance.
                thread.setContextClassLoader(owner == null ? descriptorLoader : owner);
                var project = WindowPool.windowProjectOf(owner);
                if (owner != null && project == null) throw new ProcessCanceledException();
                var service = ApplicationManager.getApplication().getService(RemoteApiProviderService.class);
                var backend = service.resolve(descriptor, continuation);
                if (owner != null && WindowPool.windowProjectOf(owner) != project)
                    throw new ProcessCanceledException();
                return backend;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }
    }

    public static final class StateObservation implements AutoCloseable {
        private final Local.Observation<Long> values;

        private StateObservation(Local.Observation<Long> values) { this.values = values; }

        /** Return the next distinct scalar for the same live window, or null until one is available. */
        public Long poll() { return values.poll(); }
        @Override public void close() { values.closeByOwner(); }
    }

    /** A project-bound mailbox of event class names. No producer, flow or event objects cross this boundary. */
    public static final class EventObservation implements AutoCloseable {
        private final Local.Observation<String> events;

        private EventObservation(Local.Observation<String> events) { this.events = events; }

        /** Return the next event type in emission order, or null when the mailbox is empty. */
        public String poll() { return events.poll(); }

        /** A successful finite source has completed; queued events may still be read. */
        public boolean isComplete() { return events.isComplete(); }

        @Override public void close() { events.closeByOwner(); }
    }

    final class Local implements RemoteApiProviderService {
        private Local() {}

        private static final int EVIDENCE_LIMIT = 32;
        private static final int OBSERVATION_QUEUE_LIMIT = 16;

        private record Registration(Class<?> provider, Function0<? extends RemoteApi<?>> factory) {}
        private static final class Registry {
            private final Map<RemoteApiDescriptor<?>, Registration> factories = new IdentityHashMap<>();
            private final Map<RemoteApiDescriptor<?>, RemoteApi<?>> instances = new IdentityHashMap<>();
            private final Set<RemoteApiDescriptor<?>> ambiguous = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            private final Set<Class<?>> failedProviders = new HashSet<>();
            private final Set<Observation<?>> observations = ConcurrentHashMap.newKeySet();
            private boolean initialized;
            private boolean initializing;
            private Throwable providerFailure;
        }

        /** Collects one synchronous contribution and severs any escaped sink on exit. */
        private static final class ProviderRegistration implements RemoteApiProvider.Sink {
            private final Map<RemoteApiDescriptor<?>, Registration> factories = new IdentityHashMap<>();
            private final Set<RemoteApiDescriptor<?>> ambiguous =
                    java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            private Thread thread = Thread.currentThread();
            private Class<?> provider;
            private Runnable requireOwner;

            private ProviderRegistration(Class<?> provider, Runnable requireOwner) {
                this.provider = provider;
                this.requireOwner = requireOwner;
            }

            @Override public synchronized <T extends RemoteApi<?>> void remoteApi(RemoteApiDescriptor<T> key,
                                                                                   Function0<T> factory) {
                if (Thread.currentThread() != thread)
                    throw new IllegalStateException("RPC provider registration is outside its callback");
                requireOwner.run();
                var registration = new Registration(provider, Objects.requireNonNull(factory));
                if (factories.putIfAbsent(Objects.requireNonNull(key), registration) != null)
                    ambiguous.add(key);
            }

            // Called only by the registering thread, which already holds the registry lock.
            private synchronized void publishInto(Registry pending) {
                requireOwner.run();
                factories.forEach((key, registration) -> {
                    if (pending.factories.putIfAbsent(key, registration) != null)
                        pending.ambiguous.add(key);
                });
                pending.ambiguous.addAll(ambiguous);
            }

            private synchronized void revoke() {
                thread = null;
                requireOwner = null;
                provider = null;
                factories.clear();
                ambiguous.clear();
            }
        }

        private volatile Registry registry = new Registry();

        @Override public Object resolve(RemoteApiDescriptor<?> descriptor, Continuation<?> continuation) {
            if (ApplicationManager.getApplication().getServiceIfCreated(RemoteApiProviderService.class) != this)
                throw new IllegalStateException("RPC registry belongs to another window");
            return lookup(descriptor, null);
        }

        private RemoteApi<?> lookup(RemoteApiDescriptor<?> descriptor, ClassLoader approvedOwner) {
            var current = registry;
            if (current == null) throw new ProcessCanceledException();
            synchronized (current) {
                requireActive(current);
                initialize(current);
                requireActive(current);
                var registration = current.factories.get(descriptor);
                if (current.ambiguous.contains(descriptor))
                    throw new IllegalStateException("Multiple RPC providers registered the same descriptor");
                if (registration == null)
                    throw new IllegalStateException("No local backend for " + descriptor.getClass().getName(), current.providerFailure);
                if (approvedOwner != null && (!ownedBy(approvedOwner, registration.provider())
                        || !WindowPool.approvesBackendProvider(approvedOwner, registration.provider())
                        || current.failedProviders.contains(registration.provider()))) {
                    throw new IllegalStateException("Backend provider is not approved and active for this window");
                }
                var backend = current.instances.computeIfAbsent(descriptor, key -> {
                    var value = Objects.requireNonNull(registration.factory().invoke(), "Null RPC backend");
                    var contract = api(descriptor);
                    var owner = WindowPool.callerWindowOwner();
                    if (contract != null && (!contract.isInstance(value) || (owner != null && !ownedBy(owner, value.getClass()))))
                        throw new IllegalStateException("RPC backend does not implement its owned descriptor API");
                    return value;
                });
                requireActive(current);
                return backend;
            }
        }

        /**
         * Read the current value of a known local state getter, using a caller-supplied ABI.
         * The caller must know the getter is read-only. No backend or flow is passed to the snapshot callback.
         */
        @Override public long readLocalState(Project project, RemoteApiDescriptor<?> descriptor,
                                   Class<? extends RemoteApi<?>> contract, String expectedAbi,
                                   Method getter, ToLongFunction<Object> snapshot) {
            var owner = WindowPool.callerWindowOwner();
            var current = registry;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            requireReadOwner(owner, project, current);
            try {
                thread.setContextClassLoader(owner);
                var flow = localState(owner, project, current, descriptor, contract, expectedAbi, getter);
                requireReadOwner(owner, project, current);
                var value = flow.getValue();
                requireReadOwner(owner, project, current);
                long result = snapshot.applyAsLong(value);
                requireReadOwner(owner, project, current);
                return result;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }

        /** Observe a local StateFlow without exporting its producer, DTO or subscription. */
        @Override public StateObservation observeLocalState(Project project, RemoteApiDescriptor<?> descriptor,
                                                  Class<? extends RemoteApi<?>> contract, String expectedAbi,
                                                  Method getter, ToLongFunction<Object> snapshot) {
            var owner = WindowPool.callerWindowOwner();
            var current = registry;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            requireReadOwner(owner, project, current);
            var observation = new Observation<Long>(this, owner, project, current, true);
            try {
                thread.setContextClassLoader(owner);
                var flow = localState(owner, project, current, descriptor, contract, expectedAbi, getter);
                startObservation(current, project, observation, (scope, continuation) -> {
                    requireReadOwner(owner, project, current);
                    observation.requireCollecting();
                    return flow.collect((value, emission) -> {
                        requireReadOwner(owner, project, current);
                        observation.requireCollecting();
                        long state = snapshot.applyAsLong(value);
                        requireReadOwner(owner, project, current);
                        observation.offer(state);
                        return Unit.INSTANCE;
                    }, continuation);
                });
                requireReadOwner(owner, project, current);
                return new StateObservation(observation);
            } catch (RuntimeException | Error failure) {
                observation.close();
                throw failure;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }

        /**
         * Observe event types from a verified read-only project Flow. Validating the getter's ABI
         * does not authorize side effects. The caller must know the getter only observes local state.
         */
        @Override public EventObservation observeLocalEvents(ProjectId id, RemoteApiDescriptor<?> descriptor,
                                                   Class<? extends RemoteApi<?>> contract, String expectedAbi,
                                                   Method getter) {
            var owner = WindowPool.callerWindowOwner();
            var project = WindowPool.windowProjectOf(owner);
            var current = registry;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            if (id == null) throw new ProcessCanceledException();
            Runnable requireOwner = () -> {
                requireReadOwner(owner, project, current);
                if (ProjectIdKt.findProjectOrNull(id) != project) throw new ProcessCanceledException();
            };
            requireOwner.run();
            var observation = new Observation<String>(this, owner, project, current, false);
            Runnable requireCollector = () -> {
                requireOwner.run();
                observation.requireCollecting();
            };
            try {
                thread.setContextClassLoader(owner);
                requireLocalContract(owner, descriptor, contract, expectedAbi);
                Class<?> expected = eventType(contract, getter);
                if (!ownedBy(owner, expected)) throw new IllegalArgumentException("Unowned local event type");
                var backend = localBackend(owner, project, current, descriptor, contract);
                startObservation(current, project, observation, (scope, continuation) ->
                        new LocalSuspendFlow(continuation, resume -> invokeGetter(getter, backend, id, resume),
                                requireCollector, (event, emission) -> {
                                    requireCollector.run();
                                    if (!expected.isInstance(event) || !ownedBy(owner, event.getClass()))
                                        throw new IllegalStateException("Invalid local event instance");
                                    observation.offer(event.getClass().getName());
                                    return Unit.INSTANCE;
                                }).start());
                requireOwner.run();
                return new EventObservation(observation);
            } catch (RuntimeException | Error failure) {
                observation.close();
                throw failure;
            } finally {
                thread.setContextClassLoader(previous);
            }
        }

        private static Class<?> eventType(Class<?> contract, Method getter) {
            var arguments = getter.getParameterTypes();
            if (getter.getDeclaringClass() != contract || getter.getReturnType() != Object.class
                    || !Modifier.isAbstract(getter.getModifiers()) || arguments.length != 2
                    || arguments[0] != ProjectId.class || arguments[1] != Continuation.class
                    || !(getter.getGenericParameterTypes()[1] instanceof ParameterizedType continuation)
                    || !(continuation.getActualTypeArguments()[0] instanceof WildcardType result)
                    || result.getLowerBounds().length != 1
                    || !(result.getLowerBounds()[0] instanceof ParameterizedType flow) || flow.getRawType() != Flow.class)
                throw new IllegalArgumentException("Expected a suspend ProjectId event Flow getter");
            var type = flow.getActualTypeArguments()[0];
            if (type instanceof WildcardType covariance && covariance.getLowerBounds().length == 0
                    && covariance.getUpperBounds().length == 1) type = covariance.getUpperBounds()[0];
            if (!(type instanceof Class<?> event) || event == Object.class)
                throw new IllegalArgumentException("Expected a concrete event type");
            return event;
        }

        private <T> void startObservation(Registry current, Project project, Observation<T> observation,
                Function2<? super CoroutineScope, ? super Continuation<? super Unit>, ?> collect) {
            current.observations.add(observation);
            requireActive(current);
            var job = ApplicationManager.launchWindowObservation(project, collect);
            job.invokeOnCompletion(failure -> {
                observation.finish(failure);
                return Unit.INSTANCE;
            });
            observation.attach(job);
        }

        private StateFlow<?> localState(ClassLoader owner, Project project, Registry current,
                                       RemoteApiDescriptor<?> descriptor, Class<? extends RemoteApi<?>> contract,
                                       String expectedAbi, Method getter) {
            requireLocalContract(owner, descriptor, contract, expectedAbi);
            if (getter.getDeclaringClass() != contract || getter.getParameterCount() != 0
                    || !Modifier.isAbstract(getter.getModifiers()) || !Flow.class.isAssignableFrom(getter.getReturnType()))
                throw new IllegalArgumentException("Expected a no-argument state getter from the approved interface");
            var backend = localBackend(owner, project, current, descriptor, contract);
            if (!(invokeGetter(getter, backend) instanceof StateFlow<?> flow))
                throw new IllegalStateException("Local state getter did not return a StateFlow");
            return flow;
        }

        private void requireLocalContract(ClassLoader owner, RemoteApiDescriptor<?> descriptor,
                                          Class<? extends RemoteApi<?>> contract, String expectedAbi) {
            if (ApplicationManager.getApplication().getServiceIfCreated(RemoteApiProviderService.class) != this)
                throw new IllegalStateException("RPC registry belongs to another window");
            if (!ownedBy(owner, descriptor.getClass()) || !ownedBy(owner, contract) || api(descriptor) != contract
                    || !interfaceAbi(contract).equals(expectedAbi))
                throw new IllegalArgumentException("Invalid local backend interface or ABI");
        }

        private RemoteApi<?> localBackend(ClassLoader owner, Project project, Registry current,
                                          RemoteApiDescriptor<?> descriptor, Class<? extends RemoteApi<?>> contract) {
            var backend = lookup(descriptor, owner);
            requireReadOwner(owner, project, current);
            if (!contract.isInstance(backend) || !ownedBy(owner, backend.getClass()))
                throw new IllegalStateException("RPC backend does not implement its owned descriptor API");
            return backend;
        }

        private static final class Observation<T> implements AutoCloseable {
            private final WeakReference<Local> service;
            private final WeakReference<Registry> registry;
            private final WeakReference<ClassLoader> owner;
            private final WeakReference<Project> project;
            private final boolean distinct;
            private final ArrayDeque<T> pending = new ArrayDeque<>();
            private T last;
            private Job job;
            private boolean stopped;
            private boolean failed;
            private boolean complete;

            private Observation(Local service, ClassLoader owner, Project project, Registry registry,
                                boolean distinct) {
                this.service = new WeakReference<>(service);
                this.owner = new WeakReference<>(owner);
                this.project = new WeakReference<>(project);
                this.registry = new WeakReference<>(registry);
                this.distinct = distinct;
            }

            private synchronized T poll() {
                requireReadable();
                return pending.poll();
            }

            private synchronized boolean isComplete() {
                requireReadable();
                return complete;
            }

            private void requireReadable() {
                var activeService = service.get();
                if (activeService == null) throw new ProcessCanceledException();
                activeService.requireReadOwner(owner.get(), project.get(), registry.get());
                if (failed) throw new IllegalStateException("Local observation failed or overflowed");
                if (stopped) throw new ProcessCanceledException();
            }

            private synchronized void requireCollecting() {
                if (stopped) throw new ProcessCanceledException();
            }

            private void closeByOwner() {
                var bound = owner.get();
                if (bound == null || WindowPool.callerWindowOwner() != bound) throw new ProcessCanceledException();
                close();
            }

            private synchronized void offer(T value) {
                if (stopped || complete || (distinct && Objects.equals(last, value))) return;
                if (pending.size() >= OBSERVATION_QUEUE_LIMIT) {
                    failed = true;
                    throw new CancellationException("Local observation queue was not drained");
                }
                pending.add(value);
                last = distinct ? value : null;
            }

            private void attach(Job collector) {
                synchronized (this) {
                    if (complete) return;
                    if (!stopped) {
                        job = collector;
                        return;
                    }
                }
                collector.cancel(null);
            }

            private synchronized Job stop(boolean failure) {
                failed |= failure;
                stopped = true;
                pending.clear();
                Job collector = job;
                detach();
                return collector;
            }

            private void detach() {
                job = null;
                var activeRegistry = registry.get();
                if (activeRegistry != null) activeRegistry.observations.remove(this);
            }

            private synchronized void finish(Throwable failure) {
                if (failure == null && !distinct && !stopped && !failed) {
                    complete = true;
                    detach();
                } else {
                    stop(failure != null && !(failure instanceof CancellationException));
                }
            }

            @Override public void close() {
                var collector = stop(false);
                if (collector != null) collector.cancel(null);
            }
        }

        private void requireReadOwner(ClassLoader owner, Project project, Registry current) {
            Cancellation.checkCancelled();
            if (owner == null || project == null || project.isDisposed() || current == null || WindowPool.callerWindowOwner() != owner
                    || WindowPool.windowProjectOf(owner) != project)
                throw new ProcessCanceledException();
            requireActive(current);
        }

        private static Object invokeGetter(Method getter, RemoteApi<?> backend, Object... arguments) {
            try {
                return getter.invoke(backend, arguments);
            } catch (IllegalAccessException inaccessible) {
                throw new IllegalArgumentException("Local observation getter is not accessible", inaccessible);
            } catch (InvocationTargetException invocation) {
                var cause = invocation.getCause();
                if (cause instanceof RuntimeException runtime) throw runtime;
                if (cause instanceof Error error) throw error;
                throw new IllegalStateException("Local observation getter failed", cause);
            }
        }

        private void initialize(Registry current) {
            if (current.initialized) return;
            if (current.initializing) throw new IllegalStateException("Recursive RPC provider registration");
            current.initializing = true;
            try {
                var pending = new Registry();
                var point = ExtensionPointName.<RemoteApiProvider>create(PROVIDER_POINT);
                var owner = WindowPool.callerWindowOwner();
                for (var provider : point.getExtensionList()) {
                    requireActive(current);
                    var registration = new ProviderRegistration(provider.getClass(), () -> {
                        requireActive(current);
                        if (WindowPool.callerWindowOwner() != owner
                                || (owner != null && WindowPool.windowProjectOf(owner) == null))
                            throw new ProcessCanceledException();
                    });
                    try {
                        provider.remoteApis(registration);
                        registration.publishInto(pending);
                    } catch (ProcessCanceledException canceled) {
                        throw canceled;
                    } catch (RuntimeException | LinkageError error) {
                        pending.providerFailure = error;
                        pending.failedProviders.add(provider.getClass());
                    } finally {
                        registration.revoke();
                    }
                }
                requireActive(current);
                current.factories.putAll(pending.factories);
                current.ambiguous.addAll(pending.ambiguous);
                current.failedProviders.addAll(pending.failedProviders);
                current.providerFailure = pending.providerFailure;
                current.initialized = true;
            } finally {
                current.initializing = false;
            }
        }

        private static Class<?> api(RemoteApiDescriptor<?> descriptor) {
            for (var type : descriptor.getClass().getGenericInterfaces()) {
                if (type instanceof ParameterizedType signature
                        && signature.getRawType() == RemoteApiDescriptor.class
                        && signature.getActualTypeArguments()[0] instanceof Class<?> contract
                        && contract.isInterface() && RemoteApi.class.isAssignableFrom(contract)) return contract;
            }
            return null;
        }

        private static boolean ownedBy(ClassLoader owner, Class<?> type) {
            var loader = type.getClassLoader();
            return loader == RemoteApi.class.getClassLoader() || (owner != null && WindowPool.windowOwnerOf(loader) == owner);
        }

        /** Inspect registrations for the acknowledged project without invoking any backend factory. */
        @Override public Capability capability(Project project, Set<String> declaredProviders) {
            var owner = WindowPool.callerWindowOwner();
            if (project == null || owner == null || WindowPool.windowProjectOf(owner) != project)
                throw new ProcessCanceledException();
            if (ApplicationManager.getApplication().getServiceIfCreated(RemoteApiProviderService.class) != this)
                throw new IllegalStateException("RPC registry belongs to another window");
            var current = registry;
            if (current == null) throw new ProcessCanceledException();
            synchronized (current) {
                requireActive(current);
                initialize(current);
                var contracts = new ArrayList<Contract>();
                boolean incomplete = current.providerFailure != null || !current.ambiguous.isEmpty();
                for (var entry : current.factories.entrySet()) {
                    var descriptor = entry.getKey();
                    var provider = entry.getValue().provider();
                    try {
                        var contract = api(descriptor);
                        if (current.ambiguous.contains(descriptor) || current.failedProviders.contains(provider)
                                || !declaredProviders.contains(provider.getName())
                                || contract == null || !ownedBy(owner, provider)
                                || !ownedBy(owner, descriptor.getClass()) || !ownedBy(owner, contract)) {
                            incomplete = true;
                            continue;
                        }
                        var existing = current.instances.get(descriptor);
                        boolean resolved = existing != null && contract.isInstance(existing) && ownedBy(owner, existing.getClass());
                        contracts.add(new Contract(provider.getName(), descriptor.getClass().getName(), contract.getName(),
                                                   interfaceAbi(contract), resolved));
                    } catch (TypeNotPresentException | LinkageError unavailable) {
                        incomplete = true;
                    }
                }
                contracts.sort(Comparator.comparing(Contract::provider)
                        .thenComparing(Contract::descriptor).thenComparing(Contract::api));
                // Names cannot distinguish separate descriptor objects with the same class and API.
                var distinct = new ArrayList<Contract>();
                int i = 0;
                while (i < contracts.size()) {
                    var value = contracts.get(i);
                    int end = i + 1;
                    while (end < contracts.size() && sameIdentity(value, contracts.get(end))) end++;
                    if (end == i + 1 && distinct.size() < EVIDENCE_LIMIT) distinct.add(value);
                    else incomplete = true;
                    i = end;
                }
                var presentProviders = new HashSet<String>();
                for (var contract : distinct) presentProviders.add(contract.provider());
                incomplete |= !presentProviders.containsAll(declaredProviders);
                requireActive(current);
                if (WindowPool.windowProjectOf(owner) != project) throw new ProcessCanceledException();
                return new Capability(List.copyOf(distinct), incomplete);
            }
        }

        private static String interfaceAbi(Class<?> contract) {
            try {
                var digest = java.security.MessageDigest.getInstance("SHA-256");
                var methods = java.util.Arrays.stream(contract.getMethods())
                        .filter(method -> !java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                        .map(method -> method.getName()
                                + java.lang.invoke.MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                                        .toMethodDescriptorString())
                        .distinct().sorted().toList();
                for (var method : methods) {
                    digest.update(method.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                }
                return java.util.HexFormat.of().formatHex(digest.digest());
            } catch (java.security.NoSuchAlgorithmException failure) {
                throw new IllegalStateException(failure);
            }
        }

        private static boolean sameIdentity(Contract first, Contract second) {
            return first.provider().equals(second.provider()) && first.descriptor().equals(second.descriptor())
                    && first.api().equals(second.api());
        }

        private void requireActive(Registry current) {
            if (registry != current) throw new ProcessCanceledException();
        }

        @Override public void dispose() {
            // Release the registry without waiting for plugin code in an in-flight factory.
            var retired = registry;
            registry = null;
            if (retired != null) retired.observations.forEach(Observation::close);
        }
    }
}
