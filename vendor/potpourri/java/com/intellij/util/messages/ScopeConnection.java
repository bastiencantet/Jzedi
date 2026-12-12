package com.intellij.util.messages;

final class ScopeConnection {
    static SimpleMessageBusConnection bind(MessageBus bus, kotlinx.coroutines.CoroutineScope scope) {
        var job = (kotlinx.coroutines.Job) scope.getCoroutineContext().get(kotlinx.coroutines.Job.Key);
        if (job == null) throw new IllegalArgumentException("A subscription scope requires a job");
        kotlinx.coroutines.JobKt.ensureActive(job);
        var connection = bus.connect();
        job.invokeOnCompletion(cause -> {
            connection.disconnect();
            return kotlin.Unit.INSTANCE;
        });
        return connection;
    }
}
