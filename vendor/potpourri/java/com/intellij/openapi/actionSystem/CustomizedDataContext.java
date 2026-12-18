package com.intellij.openapi.actionSystem;

import com.intellij.openapi.util.UserDataHolderBase;
import java.util.Objects;

/** A data provider layered over the data available from its parent context. */
public class CustomizedDataContext extends UserDataHolderBase implements DataContext, AnActionEvent.InjectedDataContextSupplier {
    public static final Object EXPLICIT_NULL = new Object();

    private final DataContext parent;
    private final DataProvider provider;
    private final boolean injected;

    protected CustomizedDataContext(DataContext parent, DataProvider provider, boolean injected) {
        this.parent = parent == null ? DataContext.EMPTY_CONTEXT : parent;
        this.provider = provider;
        this.injected = injected;
    }

    protected CustomizedDataContext(DataContext parent, boolean injected) { this(parent, null, injected); }
    protected CustomizedDataContext(boolean injected) { this(null, injected); }
    public CustomizedDataContext() { this(false); }

    public DataContext getParent() { return parent; }
    public Object getRawCustomData(String id) { return provider == null ? null : provider.getData(id); }

    @Override public Object getData(String id) {
        if (injected) {
            String injectedId = InjectedDataKeys.injectedId(id);
            if (injectedId != null) {
                Object value = lookup(injectedId);
                if (value != null && value != EXPLICIT_NULL) return value;
            }
        }
        var value = lookup(id);
        return value == EXPLICIT_NULL ? null : value;
    }

    private Object lookup(String id) {
        var value = getRawCustomData(id);
        return value == null ? parent.getData(id) : value;
    }

    @Override public DataContext getInjectedDataContext() {
        return injected ? this : new CustomizedDataContext(this, true);
    }

    public static CustomizedDataContext create(DataContext parent, DataProvider provider) {
        return new CustomizedDataContext(parent, Objects.requireNonNull(provider), false);
    }

    public static DataContext withProvider(DataContext parent, DataProvider provider) { return create(parent, provider); }
}
