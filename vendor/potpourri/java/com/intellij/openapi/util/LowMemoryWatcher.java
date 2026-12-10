package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryNotificationInfo;
import java.lang.management.MemoryType;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;

public final class LowMemoryWatcher {
    private LowMemoryWatcher() {}

    public static void register(Runnable action, Disposable parent) {
        var memory = (NotificationEmitter) ManagementFactory.getMemoryMXBean();
        for (var pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != MemoryType.HEAP || !pool.isCollectionUsageThresholdSupported()
                    || pool.getCollectionUsageThreshold() != 0) continue;
            var usage = pool.getUsage();
            if (usage != null && usage.getMax() > 0) {
                pool.setCollectionUsageThreshold(usage.getMax() - usage.getMax() / 10);
            }
        }
        var context = Thread.currentThread().getContextClassLoader();
        var active = new AtomicBoolean(true);
        NotificationListener listener = (notification, handback) -> {
            if (!active.get() || !MemoryNotificationInfo.MEMORY_COLLECTION_THRESHOLD_EXCEEDED.equals(notification.getType()))
                return;
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(context);
                action.run();
            } finally {
                thread.setContextClassLoader(previous);
            }
        };
        memory.addNotificationListener(listener, null, null);
        Disposable remove = () -> {
            active.set(false);
            try {
                memory.removeNotificationListener(listener);
            } catch (javax.management.ListenerNotFoundException alreadyRemoved) {
                // A notification source can remove a listener during its shutdown.
            }
        };
        if (!Disposer.tryRegister(parent, remove)) remove.dispose();
    }
}
