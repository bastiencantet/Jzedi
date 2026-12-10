package com.intellij.psi.search.scope.packageSet;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

public abstract class NamedScopesHolder {
    private final List<NamedScope> defaults;
    private final List<ScopeListener> listeners = new CopyOnWriteArrayList<>();
    private volatile List<NamedScope> scopes = List.of();

    protected NamedScopesHolder(NamedScope... defaults) { this.defaults = List.of(defaults); }

    public NamedScope getScope(String id) {
        return Stream.concat(scopes.stream(), defaults.stream())
                .filter(scope -> scope.getScopeId().equals(id)).findFirst().orElse(null);
    }

    public NamedScope[] getScopes() {
        return Stream.concat(scopes.stream(), defaults.stream()).toArray(NamedScope[]::new);
    }

    public void setScopes(NamedScope[] values) {
        scopes = List.of(values);
        for (ScopeListener listener : listeners) listener.scopesChanged();
    }

    public interface ScopeListener { void scopesChanged(); }

    public void addScopeListener(ScopeListener listener, Disposable parent) {
        listeners.add(listener);
        if (!Disposer.tryRegister(parent, () -> listeners.remove(listener))) listeners.remove(listener);
    }
}
