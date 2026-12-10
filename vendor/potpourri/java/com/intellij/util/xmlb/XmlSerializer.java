package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.beans.*;
import java.lang.reflect.*;
import java.util.*;
import org.jdom.Element;

/** Scalar settings, typed lists and nested beans. Type resolution always comes from the caller's bean. */
public final class XmlSerializer {
    private XmlSerializer() {}

    private record Property(Class<?> type, Method getter, Method setter, Field field) {
        Class<?> itemType() {
            Type declared = field == null ? getter.getGenericReturnType() : field.getGenericType();
            if ((type == List.class || type == ArrayList.class) && declared instanceof ParameterizedType list
                    && list.getActualTypeArguments()[0] instanceof Class<?> item && scalar(item)) return item;
            throw new SerializationException("Expected a list of scalar settings");
        }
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

    private static final class Budget {
        private int remaining = 4096;
        void take(int count, int depth) {
            remaining -= count;
            if (remaining < 0 || depth > 12) throw new SerializationException("Settings tree exceeds limits");
        }
    }

    private static void requireBean(Class<?> type, ClassLoader owner) {
        if (owner == null || type.getClassLoader() != owner || type.isArray() || type.isInterface()
                || type.isEnum() || Modifier.isAbstract(type.getModifiers()))
            throw new SerializationException("Unsupported nested setting: " + type.getName());
    }

    public static Element serialize(Object bean) {
        return serialize(bean, new Budget(), 0);
    }

    private static Element serialize(Object bean, Budget budget, int depth) {
        budget.take(1, depth);
        var root = new Element(bean.getClass().getSimpleName());
        try {
            for (var entry : properties(bean.getClass()).entrySet()) {
                budget.take(1, depth);
                Object value = entry.getValue().read(bean);
                var option = new Element("option").setAttribute("name", entry.getKey());
                if (value instanceof List<?> values) {
                    budget.take(1 + values.size(), depth);
                    var itemType = entry.getValue().itemType();
                    var list = new Element("list");
                    for (Object item : values) {
                        if (list.getChildren().size() >= 2048) throw new SerializationException("Too many settings entries");
                        if (item != null && !itemType.isInstance(item))
                            throw new SerializationException("Unexpected settings list item type");
                        var child = new Element("option");
                        if (item != null) child.setAttribute("value", format(item));
                        list.addContent(child);
                    }
                    option.addContent(list);
                } else if (value != null) {
                    if (scalar(value.getClass()) || value instanceof Enum<?>) option.setAttribute("value", format(value));
                    else {
                        Class<?> type = entry.getValue().type();
                        requireBean(type, bean.getClass().getClassLoader());
                        if (type != value.getClass()) throw new SerializationException("Polymorphic settings are unavailable");
                        option.addContent(serialize(value, budget, depth + 1));
                    }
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
        restore(bean, root, new Budget(), 0);
    }

    private static void restore(Object bean, Element root, Budget budget, int depth) {
        budget.take(1 + root.getChildren().size(), depth);
        try {
            var properties = properties(bean.getClass());
            var updates = new LinkedHashMap<Property, Object>();
            for (var option : root.getChildren("option")) {
                String name = option.getAttributeValue("name");
                if (name == null) throw new SerializationException("Missing option name");
                var property = properties.get(name);
                if (property == null) continue;
                updates.put(property, readOption(property, option, bean.getClass().getClassLoader(), budget, depth));
            }
            for (var update : updates.entrySet()) update.getKey().write(bean, update.getValue());
        } catch (ReflectiveOperationException | IntrospectionException | IllegalArgumentException error) {
            throw new SerializationException("Cannot restore settings", error);
        }
    }

    private static boolean scalar(Class<?> type) {
        return type == String.class || type == Boolean.class || type == Byte.class || type == Short.class
            || type == Integer.class || type == Long.class || type == Float.class || type == Double.class
            || type == Character.class || type.isEnum();
    }

    private static String format(Object value) {
        return value instanceof Enum<?> item ? item.name() : value.toString();
    }

    private static Object readOption(Property property, Element option, ClassLoader owner, Budget budget, int depth)
            throws ReflectiveOperationException {
        String value = option.getAttributeValue("value");
        if (option.getChildren().isEmpty()) return parse(property.type(), value);
        if (value == null && option.getChildren().size() == 1 && !List.class.isAssignableFrom(property.type())) {
            var type = property.type();
            requireBean(type, owner);
            var child = option.getChildren().get(0);
            if (!child.getName().equals(type.getSimpleName())) throw new SerializationException("Wrong nested settings type");
            Object nested = type.getConstructor().newInstance();
            restore(nested, child, budget, depth + 1);
            return nested;
        }
        var list = option.getChild("list");
        if (value != null || list == null || option.getChildren().size() != 1 || list.getChildren().size() > 2048)
            throw new SerializationException("Invalid settings list");
        budget.take(1 + list.getChildren().size(), depth);
        var type = property.itemType();
        var result = new ArrayList<>();
        for (var item : list.getChildren()) {
            if (!item.getName().equals("option") || !item.getChildren().isEmpty())
                throw new SerializationException("Invalid settings list entry");
            result.add(parse(type, item.getAttributeValue("value")));
        }
        return result;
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
