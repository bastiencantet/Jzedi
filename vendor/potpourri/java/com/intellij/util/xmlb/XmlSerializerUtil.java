package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.beans.IntrospectionException;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class XmlSerializerUtil {
    private XmlSerializerUtil() {}

    public static <T> void copyBean(T source, T target) {
        if (source == target) return;
        try {
            var copy = new Copy(source.getClass().getClassLoader());
            copy.beans.put(source, target);
            copy.properties(source, target, 0);
        } catch (ReflectiveOperationException | IntrospectionException error) {
            throw new SerializationException("Cannot copy settings", error);
        }
    }

    /** Preserve aliases and cycles inside one plugin's settings graph, never across copies. */
    private static final class Copy {
        private final ClassLoader owner;
        private final IdentityHashMap<Object, Object> beans = new IdentityHashMap<>();
        private int remaining = 4096;

        Copy(ClassLoader owner) { this.owner = owner; }

        void properties(Object source, Object target, int depth)
                throws ReflectiveOperationException, IntrospectionException {
            var targetProperties = XmlSerializer.properties(target.getClass());
            for (var entry : XmlSerializer.properties(source.getClass()).entrySet()) {
                var property = targetProperties.get(entry.getKey());
                if (property == null || !property.type().isAssignableFrom(entry.getValue().type())) continue;
                property.write(target, value(entry.getValue().readUnsafe(source), property.type(), depth + 1));
            }
        }

        private Object value(Object source, Class<?> declared, int depth)
                throws ReflectiveOperationException, IntrospectionException {
            if (--remaining < 0 || depth > 12) throw new SerializationException("Settings tree exceeds limits");
            if (source == null) return null;
            var known = beans.get(source);
            if (known != null && declared.isInstance(known)) return known;
            Class<?> type = source.getClass();
            if (type.isArray()) {
                int length = Array.getLength(source);
                if (length > remaining) throw new SerializationException("Settings array exceeds limits");
                var component = type.getComponentType();
                Object result = Array.newInstance(component, length);
                beans.put(source, result);
                if (component.isPrimitive()) {
                    remaining -= length;
                    System.arraycopy(source, 0, result, 0, length);
                } else {
                    for (int i = 0; i < length; i++)
                        Array.set(result, i, value(Array.get(source, i), component, depth + 1));
                }
                return result;
            }
            if (source instanceof List<?> list && declared.isAssignableFrom(ArrayList.class)) {
                var result = new ArrayList<>();
                beans.put(source, result);
                for (var item : list) result.add(value(item, Object.class, depth + 1));
                return result;
            }
            if (source instanceof Map<?, ?> map && declared.isAssignableFrom(LinkedHashMap.class)) {
                var result = new LinkedHashMap<>();
                beans.put(source, result);
                for (var entry : map.entrySet())
                    result.put(value(entry.getKey(), Object.class, depth + 1),
                            value(entry.getValue(), Object.class, depth + 1));
                return result;
            }
            if (source instanceof Set<?> set && declared.isAssignableFrom(LinkedHashSet.class)) {
                var result = new LinkedHashSet<>();
                beans.put(source, result);
                for (var item : set) result.add(value(item, Object.class, depth + 1));
                return result;
            }
            // Keep opaque values such as platform services and immutable plugin objects intact.
            if (owner == null || type.getClassLoader() != owner || source instanceof Enum<?>
                    || !Modifier.isPublic(type.getModifiers()) || XmlSerializer.properties(type).isEmpty()) return source;
            Object result;
            try {
                result = type.getConstructor().newInstance();
            } catch (NoSuchMethodException missing) {
                return source;
            }
            beans.put(source, result);
            properties(source, result, depth);
            return result;
        }
    }
}
