package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.beans.IntrospectionException;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class XmlSerializerUtil {
    private XmlSerializerUtil() {}

    public static <T> void copyBean(T source, T target) {
        try {
            var sourceProperties = XmlSerializer.properties(source.getClass());
            var targetProperties = XmlSerializer.properties(target.getClass());
            for (var entry : sourceProperties.entrySet()) {
                var property = targetProperties.get(entry.getKey());
                if (property == null || !property.type().isAssignableFrom(entry.getValue().type())) continue;
                var value = entry.getValue().read(source);
                property.write(target, copyValue(value, property.type()));
            }
        } catch (ReflectiveOperationException | IntrospectionException error) {
            throw new SerializationException("Cannot copy settings", error);
        }
    }

    private static Object copyValue(Object value, Class<?> declared) {
        if (value == null) return null;
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            Object result = Array.newInstance(value.getClass().getComponentType(), length);
            System.arraycopy(value, 0, result, 0, length);
            return result;
        }
        if (value instanceof List<?> list && declared.isAssignableFrom(ArrayList.class)) return new ArrayList<>(list);
        if (value instanceof Map<?, ?> map && declared.isAssignableFrom(LinkedHashMap.class)) return new LinkedHashMap<>(map);
        if (value instanceof Set<?> set && declared.isAssignableFrom(LinkedHashSet.class)) return new LinkedHashSet<>(set);
        return value;
    }
}
