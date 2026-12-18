package com.intellij.openapi.util;

import java.util.*;

public class ClassExtension<T> extends KeyedExtensionCollector<T,Class<?>> {
    public ClassExtension(String name) { super(name); }
    public final T forClass(Class<?> type) { return findSingle(type); }
    @Override protected String keyToString(Class<?> type) { return type.getName(); }
    @Override protected List<T> buildExtensions(String id, Class<?> type) {
        var keys = new LinkedHashSet<String>();
        var queue = new ArrayDeque<Class<?>>();
        queue.add(type);
        while (!queue.isEmpty()) {
            var next = queue.removeFirst();
            if (!keys.add(next.getName())) continue;
            Collections.addAll(queue, next.getInterfaces());
            if (next.getSuperclass() != null) queue.add(next.getSuperclass());
        }
        return buildExtensions(keys);
    }
}
