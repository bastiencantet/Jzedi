package com.intellij.ide;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.AsyncResult;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.wm.IdeFocusManager;
import java.awt.Component;
import java.awt.Container;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.Supplier;
import kotlin.jvm.functions.Function0;

public abstract class DataManager {
    private final Object property = new Object();
    public static final class Local extends DataManager {}
    public static DataManager getInstance() {
        return ApplicationManager.getApplication().getService(DataManager.class);
    }
    public static DataManager getInstanceIfCreated() {
        return ApplicationManager.getApplication().getServiceIfCreated(DataManager.class);
    }

    public DataContext getDataContext() {
        var focus = IdeFocusManager.getGlobalInstance();
        if (focus instanceof potpourri.WorkerFocus worker && worker.currentContext() != null)
            return worker.currentContext();
        return getDataContext(focus.getFocusOwner());
    }

    public final AsyncResult<DataContext> getDataContextFromFocus() { return AsyncResult.done(getDataContext()); }
    public Promise<DataContext> getDataContextFromFocusAsync() { return Promises.resolvedPromise(getDataContext()); }

    public DataContext getDataContext(Component component, int x, int y) {
        Component target = component instanceof Container parent
                ? SwingUtilities.getDeepestComponentAt(parent, x, y) : null;
        return getDataContext(target != null ? target : component);
    }

    public Object getCustomizedData(String id, DataContext parent, DataProvider provider) {
        return CustomizedDataContext.create(parent, provider).getData(id);
    }

    public DataContext customizeDataContext(DataContext parent, Object source) {
        if (source instanceof Component component) {
            var context = getDataContext(component);
            return CustomizedDataContext.create(parent, context::getData);
        }
        if (source instanceof UiDataProvider ui) return CustomizedDataContext.create(parent, snapshot(ui));
        if (source instanceof DataProvider provider) return CustomizedDataContext.create(parent, provider);
        return parent;
    }

    public <T> void saveInDataContext(DataContext context, Key<T> key, T value) {
        if (context instanceof UserDataHolder holder) holder.putUserData(key, value);
    }

    public <T> T loadFromDataContext(DataContext context, Key<T> key) {
        return context instanceof UserDataHolder holder ? holder.getUserData(key) : null;
    }

    public static void registerDataProvider(JComponent component, DataProvider provider) {
        component.putClientProperty(getInstance().property, provider);
    }

    public static DataProvider getDataProvider(JComponent component) {
        Object value = component.getClientProperty(getInstance().property);
        return value instanceof DataProvider provider ? provider : null;
    }

    public static void removeDataProvider(JComponent component) {
        component.putClientProperty(getInstance().property, null);
    }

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

    private static DataProvider snapshot(UiDataProvider provider) {
        var values = new HashMap<String, Supplier<?>>();
        provider.uiDataSnapshot(new DataSink() {
            public <T> void set(DataKey<T> key, T value) {
                if (value != null) values.putIfAbsent(key.getName(), () -> value);
            }
            public <T> void lazy(DataKey<T> key, Function0<? extends T> value) {
                values.putIfAbsent(key.getName(), new DeferredValue(value));
            }
        });
        return name -> {
            var value = values.get(name);
            return value == null ? null : value.get();
        };
    }

    public DataContext getDataContext(Component component) {
        if (component == null) return DataContext.EMPTY_CONTEXT;
        var providers = new ArrayList<DataProvider>();
        for (Component c = component; c != null; c = c.getParent()) {
            if (c instanceof JComponent swing && swing.getClientProperty(property) instanceof DataProvider stored)
                providers.add(stored);
            if (c instanceof UiDataProvider provider) providers.add(snapshot(provider));
            if (c instanceof DataProvider provider && !(c instanceof UiCompatibleDataProvider)) providers.add(provider);
        }
        return CustomizedDataContext.create(DataContext.EMPTY_CONTEXT, name -> {
            for (var provider : providers) {
                Object value = provider.getData(name);
                if (value != null) return value;
            }
            return PlatformCoreDataKeys.CONTEXT_COMPONENT.is(name) ? component : null;
        });
    }
}
