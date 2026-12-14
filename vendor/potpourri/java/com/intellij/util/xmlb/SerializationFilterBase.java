package com.intellij.util.xmlb;

public abstract class SerializationFilterBase implements SerializationFilter {
    @Override public boolean accepts(Accessor accessor, Object bean) {
        if (accessor == null || bean == null)
            throw new IllegalArgumentException("Serialization filters require an accessor and a bean");
        return accepts(accessor, bean, accessor.read(bean));
    }

    protected abstract boolean accepts(Accessor accessor, Object bean, Object value);
}
