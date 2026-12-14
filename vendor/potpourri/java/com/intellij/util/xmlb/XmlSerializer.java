package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.beans.*;
import java.lang.annotation.Annotation;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.IntFunction;
import org.jdom.Element;

/** Scalar settings, typed lists and arrays, and nested beans. Type resolution always comes from the caller's bean. */
public final class XmlSerializer {
    private XmlSerializer() {}

    record Property(String name, Class<?> type, Method getter, Method setter, Field field) implements Accessor {
        Class<?> itemType() {
            if ((type == List.class || type == ArrayList.class) && getGenericType() instanceof ParameterizedType list
                    && list.getActualTypeArguments()[0] instanceof Class<?> item && scalar(item)) return item;
            throw new SerializationException("Expected a list of scalar settings");
        }

        Class<?> arrayItemType() {
            var item = type.getComponentType();
            if (item != null && (item.isPrimitive() || scalar(item))) return item;
            throw new SerializationException("Expected an array of scalar settings");
        }

        @Override public Object read(Object bean) {
            try {
                return readUnsafe(bean);
            } catch (IllegalAccessException | InvocationTargetException error) {
                throw new SerializationException("Cannot read setting " + name, error);
            }
        }

        @Override public Object readUnsafe(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? getter.invoke(bean) : field.get(bean);
        }

        @Override public int readInt(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? (Integer) getter.invoke(bean) : field.getInt(bean);
        }

        @Override public long readLong(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? (Long) getter.invoke(bean) : field.getLong(bean);
        }

        @Override public float readFloat(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? (Float) getter.invoke(bean) : field.getFloat(bean);
        }

        @Override public double readDouble(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? (Double) getter.invoke(bean) : field.getDouble(bean);
        }

        @Override public boolean readBoolean(Object bean) throws IllegalAccessException, InvocationTargetException {
            return field == null ? (Boolean) getter.invoke(bean) : field.getBoolean(bean);
        }

        @Override public <T extends Annotation> T getAnnotation(Class<T> annotation) {
            if (field != null) return field.getAnnotation(annotation);
            T value = getter.getAnnotation(annotation);
            return value != null ? value : setter.getAnnotation(annotation);
        }

        @Override public <T extends Annotation> boolean isAnnotationPresent(Class<T> annotation) {
            return getAnnotation(annotation) != null;
        }

        @Override public String getName() { return name; }
        @Override public Class<?> getValueClass() { return type; }
        @Override public Type getGenericType() {
            return field == null ? getter.getGenericReturnType() : field.getGenericType();
        }
        @Override public boolean isWritable() { return true; }

        void write(Object bean, Object value) throws ReflectiveOperationException {
            if (field == null) setter.invoke(bean, value);
            else field.set(bean, value);
        }
    }

    static Map<String, Property> properties(Class<?> type) throws IntrospectionException {
        var result = new TreeMap<String, Property>();
        for (var field : type.getFields()) {
            int flags = field.getModifiers();
            if (Modifier.isStatic(flags) || Modifier.isFinal(flags) || Modifier.isTransient(flags)) continue;
            result.put(field.getName(), new Property(field.getName(), field.getType(), null, null, field));
        }
        for (var descriptor : Introspector.getBeanInfo(type, Object.class, Introspector.IGNORE_ALL_BEANINFO)
                .getPropertyDescriptors()) {
            Method getter = descriptor.getReadMethod(), setter = descriptor.getWriteMethod();
            if (getter == null || setter == null || Boolean.TRUE.equals(descriptor.getValue("transient"))) continue;
            result.put(descriptor.getName(), new Property(descriptor.getName(), descriptor.getPropertyType(), getter, setter, null));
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
        return serialize(bean, null);
    }

    public static Element serialize(Object bean, SerializationFilter filter) {
        if (bean == null) throw new IllegalArgumentException("Missing settings bean");
        return serialize(bean, filter, new Budget(), 0);
    }

    private static Element serialize(Object bean, SerializationFilter filter, Budget budget, int depth) {
        budget.take(1, depth);
        var root = new Element(bean.getClass().getSimpleName());
        try {
            for (var property : properties(bean.getClass()).values()) {
                budget.take(1, depth);
                if (filter != null && !filter.accepts(property, bean)) continue;
                Object value = property.readUnsafe(bean);
                var option = new Element("option").setAttribute("name", property.name());
                if (value instanceof List<?> values) {
                    option.addContent(writeCollection("list", values.size(), values::get, property.itemType(), budget, depth));
                } else if (value != null && property.type().isArray()) {
                    option.addContent(writeCollection("array", Array.getLength(value), index -> Array.get(value, index),
                            property.arrayItemType(), budget, depth));
                } else if (value != null) {
                    if (scalar(value.getClass()) || value instanceof Enum<?>) option.setAttribute("value", format(value));
                    else {
                        Class<?> type = property.type();
                        requireBean(type, bean.getClass().getClassLoader());
                        if (type != value.getClass()) throw new SerializationException("Polymorphic settings are unavailable");
                        option.addContent(serialize(value, filter, budget, depth + 1));
                    }
                }
                root.addContent(option);
            }
            return root;
        } catch (ReflectiveOperationException | IntrospectionException error) {
            throw new SerializationException("Cannot read settings", error);
        }
    }

    private static Element writeCollection(String tag, int size, IntFunction<Object> itemAt, Class<?> itemType,
                                           Budget budget, int depth) {
        if (size > 2048) throw new SerializationException("Too many settings entries");
        budget.take(1 + size, depth);
        var collection = new Element(tag);
        for (int i = 0; i < size; i++) {
            Object item = itemAt.apply(i);
            if (item != null && !itemType.isPrimitive() && !itemType.isInstance(item))
                throw new SerializationException("Unexpected settings collection item type");
            var child = new Element("option");
            if (item != null) child.setAttribute("value", format(item));
            collection.addContent(child);
        }
        return collection;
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
        var isArray = property.type().isArray();
        var isList = List.class.isAssignableFrom(property.type());
        if (!isArray && !isList && value == null && option.getChildren().size() == 1) {
            var type = property.type();
            requireBean(type, owner);
            var child = option.getChildren().get(0);
            if (!child.getName().equals(type.getSimpleName())) throw new SerializationException("Wrong nested settings type");
            Object nested = type.getConstructor().newInstance();
            restore(nested, child, budget, depth + 1);
            return nested;
        }
        var collection = option.getChild(isArray ? "array" : "list");
        if (value != null || collection == null || option.getChildren().size() != 1
                || collection.getChildren().size() > 2048)
            throw new SerializationException("Invalid settings collection");
        var items = collection.getChildren();
        budget.take(1 + items.size(), depth);
        var type = isArray ? property.arrayItemType() : property.itemType();
        if (isArray) {
            var result = Array.newInstance(type, items.size());
            for (int i = 0; i < items.size(); i++) Array.set(result, i, readItem(type, items.get(i)));
            return result;
        }
        var result = new ArrayList<>();
        for (var item : items) result.add(readItem(type, item));
        return result;
    }

    private static Object readItem(Class<?> type, Element item) {
        if (!item.getName().equals("option") || !item.getChildren().isEmpty())
            throw new SerializationException("Invalid settings collection entry");
        return parse(type, item.getAttributeValue("value"));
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
