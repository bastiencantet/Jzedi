package com.intellij.openapi.options;

import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.util.Getter;
import com.intellij.openapi.util.Setter;
import com.intellij.ui.dsl.builder.BuilderKt;
import com.intellij.ui.dsl.builder.Panel;
import java.beans.Introspector;
import java.beans.IntrospectionException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JLabel;
import kotlin.reflect.KMutableProperty0;

public abstract class BeanConfigurable<T> implements UiDslUnnamedConfigurable {
    private final T instance;
    private final List<Checkbox> fields = new ArrayList<>();
    private String title;
    private DialogPanel panel;

    private record Checkbox(String title, Getter<Boolean> read, Setter<? super Boolean> write) {}

    protected BeanConfigurable(T instance) { this(instance, null); }

    protected BeanConfigurable(T instance, String title) {
        this.instance = Objects.requireNonNull(instance);
        this.title = title;
    }

    protected final T getInstance() { return instance; }
    public final String getTitle() { return title; }
    protected final void setTitle(String title) { this.title = title; }

    protected final void checkBox(String title, Getter<Boolean> getter, Setter<? super Boolean> setter) {
        fields.add(new Checkbox(title, Objects.requireNonNull(getter), Objects.requireNonNull(setter)));
    }

    protected final void checkBox(String title, KMutableProperty0<Boolean> property) {
        checkBox(title, property::get, property::set);
    }

    protected final void checkBox(String fieldName, String title) {
        try {
            Field field = instance.getClass().getField(fieldName);
            if ((field.getType() != boolean.class && field.getType() != Boolean.class) ||
                java.lang.reflect.Modifier.isFinal(field.getModifiers()) ||
                java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                throw new IllegalArgumentException("Expected a writable boolean field: " + fieldName);
            }
            checkBox(title, () -> read(field), value -> write(field, value));
        } catch (NoSuchFieldException absent) {
            bindBeanProperty(fieldName, title);
        }
    }

    private void bindBeanProperty(String fieldName, String title) {
        try {
            for (var property : Introspector.getBeanInfo(instance.getClass()).getPropertyDescriptors()) {
                if (!property.getName().equals(fieldName)) continue;
                var getter = property.getReadMethod();
                var setter = property.getWriteMethod();
                if (getter != null && setter != null &&
                    (property.getPropertyType() == boolean.class || property.getPropertyType() == Boolean.class)) {
                    checkBox(title, () -> (Boolean)invoke(getter), value -> invoke(setter, value));
                    return;
                }
            }
        } catch (IntrospectionException failure) {
            throw new IllegalArgumentException("Cannot inspect bean", failure);
        }
        throw new IllegalArgumentException("No writable boolean property: " + fieldName);
    }

    private Boolean read(Field field) {
        try { return (Boolean)field.get(instance); }
        catch (IllegalAccessException failure) { throw new IllegalStateException(failure); }
    }

    private void write(Field field, Boolean value) {
        try { field.set(instance, value); }
        catch (IllegalAccessException failure) { throw new IllegalStateException(failure); }
    }

    private Object invoke(java.lang.reflect.Method method, Object... args) {
        try { return method.invoke(instance, args); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    @Override public JComponent createComponent() {
        if (panel == null) {
            panel = BuilderKt.panel(dsl -> { createContent(dsl); return null; });
            panel.reset();
        }
        return panel;
    }

    @Override public void createContent(Panel content) {
        for (var field : fields) {
            content.row((JLabel)null, row -> {
                var cell = row.checkBox(field.title());
                var box = cell.getComponent();
                box.setSelected(Boolean.TRUE.equals(field.read().get()));
                return cell.onReset(() -> { box.setSelected(Boolean.TRUE.equals(field.read().get())); return null; })
                           .onIsModified(() -> box.isSelected() != Boolean.TRUE.equals(field.read().get()))
                           .onApply(() -> {
                               if (box.isSelected() != Boolean.TRUE.equals(field.read().get())) {
                                   field.write().set(box.isSelected());
                               }
                               return null;
                           });
            });
        }
    }

    @Override public boolean isModified() { return panel != null && panel.isModified(); }
    @Override public void reset() { if (panel != null) panel.reset(); }
    @Override public void apply() { if (panel != null) panel.apply(); }
    @Override public void disposeUIResources() { panel = null; }
}
