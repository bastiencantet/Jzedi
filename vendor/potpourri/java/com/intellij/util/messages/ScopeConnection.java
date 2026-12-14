package com.intellij.util.messages;

final class ScopeConnection {
    static SimpleMessageBusConnection bind(MessageBus bus, kotlinx.coroutines.CoroutineScope scope) {
        var job = (kotlinx.coroutines.Job) scope.getCoroutineContext().get(kotlinx.coroutines.Job.Key);
        if (job == null) throw new IllegalArgumentException("A subscription scope requires a job");
        kotlinx.coroutines.JobKt.ensureActive(job);
        var connection = bus.connect();
        try {
            var handle = job.invokeOnCompletion(cause -> {
                connection.disconnect();
                return kotlin.Unit.INSTANCE;
            });
            if (connection instanceof LocalMessageBus.Connection local)
                local.releaseOnDisconnect(handle::dispose);
            return connection;
        } catch (RuntimeException | LinkageError failure) {
            connection.disconnect();
            throw failure;
        }
    }
}
