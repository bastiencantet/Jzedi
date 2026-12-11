package com.intellij.ide;

import com.intellij.openapi.actionSystem.*;
import java.awt.Component;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.Supplier;
import kotlin.jvm.functions.Function0;

public abstract class DataManager {
    private static final DataManager INSTANCE = new DataManager() {};
    public static DataManager getInstance() { return INSTANCE; }

    private static final class DeferredValue implements Supplier<Object> {
        private Function0<?> computation;
        private Object value;

        DeferredValue(Function0<?> computation) { this.computation = computation; }

        @Override public synchronized Object get() {
            if (computation != null) {
                value = computation.invoke();
                computation = null;
            }
            return value;
        }
    }

    public DataContext getDataContext(Component component) {
        var providers = new ArrayList<DataProvider>();
        for (Component c = component; c != null; c = c.getParent()) {
            if (c instanceof UiDataProvider provider) {
                var values = new HashMap<String, Supplier<?>>();
                provider.uiDataSnapshot(new DataSink() {
                    public <T> void set(DataKey<T> key, T value) {
                        if (value != null) values.putIfAbsent(key.getName(), () -> value);
                    }
                    public <T> void lazy(DataKey<T> key, Function0<? extends T> value) {
                        values.putIfAbsent(key.getName(), new DeferredValue(value));
                    }
                });
                providers.add(name -> {
                    var value = values.get(name);
                    return value == null ? null : value.get();
                });
            }
            if (c instanceof DataProvider provider && !(c instanceof UiCompatibleDataProvider)) providers.add(provider);
        }
        return name -> {
            for (var provider : providers) {
                Object value = provider.getData(name);
                if (value != null) return value;
            }
            return null;
        };
    }
}
