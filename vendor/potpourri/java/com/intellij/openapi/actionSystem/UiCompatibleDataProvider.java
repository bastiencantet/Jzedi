package com.intellij.openapi.actionSystem;

/** Exposes the same snapshot to legacy action callers and Swing data contexts. */
public interface UiCompatibleDataProvider extends UiDataProvider, DataProvider {
    @Override default Object getData(String dataId) {
        var result = new java.util.concurrent.atomic.AtomicReference<Object>();
        uiDataSnapshot(new DataSink() {
            @Override public <T> void set(DataKey<T> key, T value) {
                if (key.is(dataId)) result.compareAndSet(null, value);
            }

            @Override public <T> void lazy(DataKey<T> key, kotlin.jvm.functions.Function0<? extends T> value) {
                if (key.is(dataId) && result.get() == null) result.set(value.invoke());
            }
        });
        return result.get();
    }
}
