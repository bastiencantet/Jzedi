package com.intellij.codeInsight.lookup;

import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.properties.ReadWriteProperty;
import kotlin.reflect.KProperty;

public final class LookupPresentation {
    private static final KProperty<?> COUNT_PROPERTY = countProperty();
    private final LookupPositionStrategy positionStrategy;
    private final boolean mostRelevantOnTop;
    private final ReadWriteProperty<LookupPresentation, Integer> maxVisibleItemsProperty;

    @SuppressWarnings("unchecked")
    public LookupPresentation(LookupPositionStrategy positionStrategy, boolean mostRelevantOnTop,
            ReadWriteProperty<? super LookupPresentation, Integer> maxVisibleItemsProperty, DefaultConstructorMarker marker) {
        this.positionStrategy = Objects.requireNonNull(positionStrategy);
        this.mostRelevantOnTop = mostRelevantOnTop;
        this.maxVisibleItemsProperty = (ReadWriteProperty<LookupPresentation, Integer>) Objects.requireNonNull(maxVisibleItemsProperty);
    }

    public LookupPositionStrategy getPositionStrategy() { return positionStrategy; }
    public boolean getMostRelevantOnTop() { return mostRelevantOnTop; }
    public ReadWriteProperty<LookupPresentation, Integer> getMaxVisibleItemsProperty() { return maxVisibleItemsProperty; }
    public int getMaxVisibleItemsCount() { return maxVisibleItemsProperty.getValue(this, COUNT_PROPERTY); }
    public void setMaxVisibleItemsCount(int count) {
        if (count < 1) throw new IllegalArgumentException("The lookup requires at least one visible row");
        maxVisibleItemsProperty.setValue(this, COUNT_PROPERTY, count);
    }

    private static KProperty<?> countProperty() {
        try {
            var type = Class.forName("kotlin.jvm.internal.MutablePropertyReference1Impl");
            return (KProperty<?>) type.getConstructor(Class.class, String.class, String.class, int.class)
                    .newInstance(LookupPresentation.class, "maxVisibleItemsCount", "getMaxVisibleItemsCount()I", 0);
        } catch (ClassNotFoundException absent) {
            return new KProperty<Integer>() {
                public String getName() { return "maxVisibleItemsCount"; }
            };
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot create metadata for the lookup row limit", failure);
        }
    }

    public static final class Builder {
        private LookupPositionStrategy position = LookupPositionStrategy.PREFER_BELOW;
        private boolean mostRelevantOnTop = true;
        private ReadWriteProperty<? super LookupPresentation, Integer> maxItems;

        public Builder() {}
        public Builder(LookupPresentation base) {
            position = base.positionStrategy;
            mostRelevantOnTop = base.mostRelevantOnTop;
            maxItems = base.maxVisibleItemsProperty;
        }

        public Builder withPositionStrategy(LookupPositionStrategy value) {
            position = Objects.requireNonNull(value);
            return this;
        }
        public Builder withMostRelevantOnTop(boolean value) {
            mostRelevantOnTop = value;
            return this;
        }
        public Builder withMaxVisibleItemsCount(ReadWriteProperty<? super LookupPresentation, Integer> value) {
            maxItems = Objects.requireNonNull(value);
            return this;
        }
        public LookupPresentation build() {
            return new LookupPresentation(position, mostRelevantOnTop, maxItems == null ? new RowCount() : maxItems, null);
        }
    }

    private static final class RowCount implements ReadWriteProperty<LookupPresentation, Integer> {
        private int value = 8;
        @Override public Integer getValue(LookupPresentation receiver, KProperty<?> property) { return value; }
        @Override public void setValue(LookupPresentation receiver, KProperty<?> property, Integer count) { value = count; }
    }
}
