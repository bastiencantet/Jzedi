package com.intellij.psi.search.searches;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.QueryExecutor;
import com.intellij.util.QueryFactory;
import java.util.ArrayList;
import java.util.List;

public class ExtensibleQueryFactory<R,P> extends QueryFactory<R,P> {
    private final ExtensionPointName<QueryExecutor<R,P>> point;
    protected ExtensibleQueryFactory() { point = null; }
    protected ExtensibleQueryFactory(ExtensionPointName<QueryExecutor<R,P>> point) { this.point = point; }
    protected ExtensibleQueryFactory(String name) { this(ExtensionPointName.create(name)); }

    public void registerExecutor(QueryExecutor<R,P> executor, Disposable owner) {
        registerExecutor(executor);
        Disposer.register(owner, () -> unregisterExecutor(executor));
    }
    @Override protected List<QueryExecutor<R,P>> getExecutors() {
        var result = new ArrayList<>(super.getExecutors());
        if (point != null) result.addAll(point.getExtensionList());
        return result;
    }
}
