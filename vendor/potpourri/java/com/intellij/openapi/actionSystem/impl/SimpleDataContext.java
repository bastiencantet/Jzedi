package com.intellij.openapi.actionSystem.impl;

import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.CustomizedDataContext;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.project.Project;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class SimpleDataContext extends CustomizedDataContext {
    public static final DataContext EMPTY_CONTEXT = DataContext.EMPTY_CONTEXT;

    private SimpleDataContext(Map<String, Object> values, DataContext parent) {
        super(parent, values::get, false);
    }

    public static DataContext getSimpleContext(String id, Object value, DataContext parent) {
        return new SimpleDataContext(Map.of(Objects.requireNonNull(id), Objects.requireNonNull(value)), parent);
    }

    public static <T> DataContext getSimpleContext(DataKey<? super T> key, T value, DataContext parent) {
        return getSimpleContext(key.getName(), value, parent);
    }

    public static <T> DataContext getSimpleContext(DataKey<? super T> key, T value) {
        return getSimpleContext(key, value, null);
    }

    public static DataContext getSimpleContext(Map<String, Object> values, DataContext parent) {
        var snapshot = new HashMap<String, Object>();
        values.forEach((key, value) -> snapshot.put(Objects.requireNonNull(key), value == null ? EXPLICIT_NULL : value));
        return new SimpleDataContext(Map.copyOf(snapshot), parent);
    }

    public static DataContext getProjectContext(Project project) {
        return getSimpleContext(CommonDataKeys.PROJECT, project);
    }

    public static Builder builder() { return new Builder(null); }

    public static final class Builder {
        private DataContext parent;
        private final Map<String, Object> values = new HashMap<>();

        Builder(DataContext parent) { this.parent = parent; }

        public Builder setParent(DataContext parent) {
            this.parent = parent;
            return this;
        }

        public <T> Builder add(DataKey<? super T> key, T value) {
            Objects.requireNonNull(key);
            if (value != null) values.put(key.getName(), value);
            return this;
        }

        public Builder addNull(DataKey<?> key) {
            values.put(key.getName(), EXPLICIT_NULL);
            return this;
        }

        public Builder addAll(DataContext source, DataKey<?>... keys) {
            if (keys.length == 0) throw new IllegalArgumentException("Expected at least one data key");
            for (var key : keys) copy(source, key);
            return this;
        }

        private <T> void copy(DataContext source, DataKey<T> key) { add(key, key.getData(source)); }

        public DataContext build() {
            if (values.isEmpty() && parent == null) return EMPTY_CONTEXT;
            return new SimpleDataContext(Map.copyOf(values), parent);
        }
    }
}
