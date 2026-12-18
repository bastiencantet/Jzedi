package com.intellij.psi.codeStyle;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.jdom.Element;

final class CodeStyleFields {
    private static final ClassValue<List<Field>> FIELDS = new ClassValue<>() {
        @Override protected List<Field> computeValue(Class<?> type) {
            return Arrays.stream(type.getFields())
                    .filter(field -> !Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers()))
                    .sorted(Comparator.comparing(Field::getName)).toList();
        }
    };

    private CodeStyleFields() {}

    private static Object get(Field field, Object bean) {
        try {
            if (!field.canAccess(bean)) field.trySetAccessible();
            return field.get(bean);
        } catch (IllegalAccessException error) { throw new IllegalStateException("Cannot read " + field, error); }
    }

    private static void set(Field field, Object bean, Object value) {
        try {
            if (!field.canAccess(bean)) field.trySetAccessible();
            field.set(bean, value);
        } catch (IllegalAccessException error) { throw new IllegalStateException("Cannot write " + field, error); }
    }

    static void copy(Object from, Object to) {
        for (var field : FIELDS.get(from.getClass())) {
            if (field.getDeclaringClass().isInstance(to)) set(field, to, get(field, from));
        }
    }

    static boolean equal(Object left, Object right) {
        if (left.getClass() != right.getClass()) return false;
        return FIELDS.get(left.getClass()).stream().allMatch(field -> Objects.equals(get(field, left), get(field, right)));
    }

    static int hash(Object bean) {
        return FIELDS.get(bean.getClass()).stream().map(field -> get(field, bean)).toList().hashCode();
    }

    static void read(Element element, Object bean) {
        for (var option : element.getChildren("option")) {
            var value = option.getAttributeValue("value");
            if (value == null) continue;
            for (var field : FIELDS.get(bean.getClass())) {
                if (!field.getName().equals(option.getAttributeValue("name"))) continue;
                var type = field.getType();
                if (type == int.class) set(field, bean, Integer.parseInt(value));
                if (type == boolean.class) set(field, bean, Boolean.parseBoolean(value));
                if (type == String.class) set(field, bean, value);
                break;
            }
        }
    }

    static void write(Element element, Object bean, Object defaults) {
        for (var field : FIELDS.get(bean.getClass())) {
            var type = field.getType();
            if (type != int.class && type != boolean.class && type != String.class) continue;
            var value = get(field, bean);
            if (value != null && (defaults == null || !Objects.equals(value, get(field, defaults)))) {
                element.addContent(new Element("option").setAttribute("name", field.getName())
                        .setAttribute("value", value.toString()));
            }
        }
    }

    static List<Integer> readMargins(Element element, List<Integer> current) {
        for (var option : element.getChildren("option")) {
            if (!"SOFT_MARGINS".equals(option.getAttributeValue("name"))) continue;
            var value = option.getAttributeValue("value", "");
            return value.isBlank() ? List.of() : Arrays.stream(value.split(",")).map(String::trim).map(Integer::valueOf).toList();
        }
        return current;
    }

    static void writeMargins(Element element, List<Integer> margins) {
        if (!margins.isEmpty()) element.addContent(new Element("option").setAttribute("name", "SOFT_MARGINS")
                .setAttribute("value", margins.stream().map(Object::toString).collect(Collectors.joining(","))));
    }
}
