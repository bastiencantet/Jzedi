package com.intellij.psi.search;

public class PsiSearchRequest {
    public final SearchScope searchScope;
    public final String word;
    public final short searchContext;
    public final boolean caseSensitive;
    public final RequestResultProcessor processor;
    public final String containerName;
    private final SearchSession session;

    PsiSearchRequest(SearchScope scope, String word, short context, boolean sensitive, String container,
                     SearchSession session, RequestResultProcessor processor) {
        this.searchScope = scope;
        this.word = word;
        searchContext = context;
        caseSensitive = sensitive;
        containerName = container;
        this.session = session;
        this.processor = processor;
    }
    public SearchSession getSearchSession() { return session; }
}
