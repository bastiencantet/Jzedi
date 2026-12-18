package com.intellij.psi.search;

import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.PsiReference;
import com.intellij.util.PairProcessor;
import com.intellij.util.Processor;
import com.intellij.util.Query;

public final class QuerySearchRequest {
    public final Query<PsiReference> query;
    public final SearchRequestCollector collector;
    public final Processor<? super PsiReference> processor;
    public QuerySearchRequest(Query<PsiReference> query, SearchRequestCollector collector, boolean read,
                              PairProcessor<? super PsiReference, ? super SearchRequestCollector> action) {
        this.query = query;
        this.collector = collector;
        this.processor = reference -> read ? ReadAction.compute(() -> action.process(reference, collector))
                : action.process(reference, collector);
    }
    public boolean runQuery() { return query.forEach(processor); }
}
