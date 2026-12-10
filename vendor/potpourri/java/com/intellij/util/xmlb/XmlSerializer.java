package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.beans.*;
import java.lang.reflect.*;
import java.util.*;
import org.jdom.Element;

/** Public scalar settings only. Type resolution always comes from the caller's bean. */
public final class XmlSerializer {
    private XmlSerializer() {}

    private record Property(Class<?> type, Method getter, Method setter, Field field) {
        Object read(Object bean) throws ReflectiveOperationException {
            return field == null ? getter.invoke(bean) : field.get(bean);
        }
        void write(Object bean, Object value) throws ReflectiveOperationException {
            if (field == null) setter.invoke(bean, value);
            else field.set(bean, value);
        }
    }

    private static Map<String, Property> properties(Class<?> type) throws IntrospectionException {
        var result = new TreeMap<String, Property>();
        for (var field : type.getFields()) {
            int flags = field.getModifiers();
            if (Modifier.isStatic(flags) || Modifier.isFinal(flags) || Modifier.isTransient(flags)) continue;
            result.put(field.getName(), new Property(field.getType(), null, null, field));
        }
        for (var descriptor : Introspector.getBeanInfo(type, Object.class, Introspector.IGNORE_ALL_BEANINFO)
                .getPropertyDescriptors()) {
            Method getter = descriptor.getReadMethod(), setter = descriptor.getWriteMethod();
            if (getter == null || setter == null || Boolean.TRUE.equals(descriptor.getValue("transient"))) continue;
            result.put(descriptor.getName(), new Property(descriptor.getPropertyType(), getter, setter, null));
        }
        return result;
    }

    public static Element serialize(Object bean) {
        var root = new Element(bean.getClass().getSimpleName());
        try {
            for (var entry : properties(bean.getClass()).entrySet()) {
                Object value = entry.getValue().read(bean);
                var option = new Element("option").setAttribute("name", entry.getKey());
                if (value != null) {
                    if (!(value instanceof String || value instanceof Boolean || value instanceof Byte
                            || value instanceof Short || value instanceof Integer || value instanceof Long
                            || value instanceof Float || value instanceof Double || value instanceof Character
                            || value instanceof Enum<?>))
                        throw new SerializationException("Unsupported settings property: " + entry.getKey());
                    option.setAttribute("value", value instanceof Enum<?> item ? item.name() : value.toString());
                }
                root.addContent(option);
            }
            return root;
        } catch (ReflectiveOperationException | IntrospectionException error) {
            throw new SerializationException("Cannot read settings", error);
        }
    }

    public static <T> T deserialize(Element root, Class<T> type) {
        try {
            T bean = type.getConstructor().newInstance();
            deserializeInto(bean, root);
            return bean;
        } catch (ReflectiveOperationException error) {
            throw new SerializationException("Cannot create settings object", error);
        }
    }

    public static void deserializeInto(Object bean, Element root) {
        try {
            var properties = properties(bean.getClass());
            var updates = new LinkedHashMap<Property, Object>();
            for (var option : root.getChildren("option")) {
                String name = option.getAttributeValue("name");
                if (name == null) throw new SerializationException("Missing option name");
                var property = properties.get(name);
                if (property == null) continue;
                if (!option.getChildren().isEmpty()) throw new SerializationException("Nested settings are unavailable");
                updates.put(property, parse(property.type(), option.getAttributeValue("value")));
            }
            for (var update : updates.entrySet()) update.getKey().write(bean, update.getValue());
        } catch (ReflectiveOperationException | IntrospectionException | IllegalArgumentException error) {
            throw new SerializationException("Cannot restore settings", error);
        }
    }

    private static Object parse(Class<?> type, String value) {
        if (value == null) {
            if (type.isPrimitive()) throw new SerializationException("Missing scalar value");
            return null;
        }
        if (type == String.class) return value;
        if (type == boolean.class || type == Boolean.class) {
            if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value))
                throw new SerializationException("Invalid boolean");
            return Boolean.valueOf(value);
        }
        if (type == byte.class || type == Byte.class) return Byte.valueOf(value);
        if (type == short.class || type == Short.class) return Short.valueOf(value);
        if (type == int.class || type == Integer.class) return Integer.valueOf(value);
        if (type == long.class || type == Long.class) return Long.valueOf(value);
        if (type == float.class || type == Float.class) return Float.valueOf(value);
        if (type == double.class || type == Double.class) return Double.valueOf(value);
        if ((type == char.class || type == Character.class) && value.length() == 1) return value.charAt(0);
        if (type.isEnum()) {
            for (var item : type.getEnumConstants()) if (((Enum<?>)item).name().equals(value)) return item;
        }
        throw new SerializationException("Unsupported settings type or value: " + type.getName());
    }
}
