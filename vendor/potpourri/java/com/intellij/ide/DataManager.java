package com.intellij.ide;

import com.intellij.openapi.actionSystem.*;
import java.awt.Component;
import java.util.ArrayList;
import java.util.HashMap;

public abstract class DataManager {
    private static final DataManager INSTANCE = new DataManager() {};
    public static DataManager getInstance() { return INSTANCE; }

    public DataContext getDataContext(Component component) {
        var providers = new ArrayList<DataProvider>();
        for (Component c = component; c != null; c = c.getParent()) {
            if (c instanceof UiDataProvider provider) {
                var values = new HashMap<String, Object>();
                provider.uiDataSnapshot(new DataSink() {
                    public <T> void set(DataKey<T> key, T value) {
                        if (value != null) values.putIfAbsent(key.getName(), value);
                    }
                });
                providers.add(values::get);
            }
            if (c instanceof DataProvider provider) providers.add(provider);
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
