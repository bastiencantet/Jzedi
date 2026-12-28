package com.intellij.util.xmlb;

import com.intellij.serialization.SerializationException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Function;
import org.jdom.Element;

public class SkipDefaultValuesSerializationFilters extends SerializationFilterBase {
    private final Map<Class<?>, Object> defaults = new WeakHashMap<>();

    public SkipDefaultValuesSerializationFilters() {}

    public SkipDefaultValuesSerializationFilters(Object... defaultBeans) {
        for (var bean : defaultBeans) defaults.put(bean.getClass(), bean);
    }

    @Override protected boolean accepts(Accessor accessor, Object bean, Object value) {
        if (accessor == null || bean == null)
            throw new IllegalArgumentException("Serialization filters require an accessor and a bean");
        Object defaultValue = accessor.read(getDefaultBean(bean));
        if (value instanceof Element element && defaultValue instanceof Element defaultElement)
            return !equalElements(element, defaultElement);
        if (value instanceof Object[] array && defaultValue instanceof Object[] defaultArray)
            return !Arrays.equals(array, defaultArray);
        if (value instanceof CharSequence text && defaultValue instanceof CharSequence defaultText)
            return CharSequence.compare(text, defaultText) != 0;
        return !Objects.equals(value, defaultValue);
    }

    Object getDefaultBean(Object bean) {
        if (bean == null) throw new IllegalArgumentException("Missing settings bean");
        return getDefaultValue(bean.getClass());
    }

    public Object getDefaultValue(Class<?> type) {
        return getDefaultValue(type, this::createDefault);
    }

    public Object getDefaultValue(Class<?> type, Function<Class<?>, Object> factory) {
        var value = defaults.computeIfAbsent(type, factory);
        if (value == null) throw new IllegalStateException("The default settings factory returned null");
        return value;
    }

    protected void configure(Object bean) {
        if (bean == null) throw new IllegalArgumentException("Missing default settings bean");
    }

    private Object createDefault(Class<?> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            if (!constructor.trySetAccessible()) throw new IllegalAccessException(type.getName());
            var value = constructor.newInstance();
            configure(value);
            return value;
        } catch (ReflectiveOperationException error) {
            throw new SerializationException("Cannot create default settings for " + type.getName(), error);
        }
    }

    private record Elements(Element value, Element baseline) {}

    private static boolean equalElements(Element value, Element baseline) {
        var pending = new ArrayDeque<Elements>();
        pending.push(new Elements(value, baseline));
        while (!pending.isEmpty()) {
            var pair = pending.pop();
            var left = pair.value();
            var right = pair.baseline();
            var leftChildren = left.getChildren();
            var rightChildren = right.getChildren();
            if (!left.getName().equals(right.getName()) || leftChildren.size() != rightChildren.size()
                    || !attributes(left).equals(attributes(right))) return false;
            for (int i = 0; i < leftChildren.size(); i++)
                pending.push(new Elements(leftChildren.get(i), rightChildren.get(i)));
        }
        return true;
    }

    private static java.util.List<String> attributes(org.jdom.Element element) {
        var result = new ArrayList<String>();
        for (var attribute : element.getAttributes()) {
            result.add(attribute.getName());
            result.add(attribute.getValue());
        }
        return result;
    }
}
