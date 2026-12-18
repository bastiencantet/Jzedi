package com.intellij.psi.search;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.util.Processor;
import java.util.ArrayList;
import java.util.List;

public class SearchRequestCollector {
    private final SearchSession session;
    private final List<PsiSearchRequest> words = new ArrayList<>();
    private final List<QuerySearchRequest> queries = new ArrayList<>();
    private final List<Processor<? super Processor<? super PsiReference>>> actions = new ArrayList<>();
    public SearchRequestCollector(SearchSession session) { this.session = session; }
    public SearchSession getSearchSession() { return session; }
    public void searchWord(String word, SearchScope scope, boolean sensitive, PsiElement target) {
        searchWord(word, scope, UsageSearchContext.ANY, sensitive, target);
    }
    public void searchWord(String word, SearchScope scope, short context, boolean sensitive, PsiElement target) {
        searchWord(word, scope, context, sensitive, target, new RequestResultProcessor(target) {
            @Override public boolean processTextOccurrence(PsiElement element, int offset, Processor<? super PsiReference> out) {
                for (var ref : element.getReferences()) {
                    if (ref.getRangeInElement().containsOffset(offset) && ref.isReferenceTo(target) && !out.process(ref))
                        return false;
                }
                return true;
            }
        });
    }
    public void searchWord(String word, SearchScope scope, short context, boolean sensitive, PsiElement target,
                           RequestResultProcessor processor) {
        searchWord(word, scope, context, sensitive, processor);
    }
    public synchronized void searchWord(String word, SearchScope scope, short context, boolean sensitive,
                                        RequestResultProcessor processor) {
        if (!word.isEmpty()) words.add(new PsiSearchRequest(scope, word, context, sensitive, null, session, processor));
    }
    public synchronized void searchQuery(QuerySearchRequest request) { queries.add(request); }
    public synchronized void searchCustom(Processor<? super Processor<? super PsiReference>> action) { actions.add(action); }
    private static <T> List<T> drain(List<T> source) {
        var copy = List.copyOf(source);
        source.clear();
        return copy;
    }
    public synchronized List<PsiSearchRequest> takeSearchRequests() { return drain(words); }
    public synchronized List<QuerySearchRequest> takeQueryRequests() { return drain(queries); }
    public synchronized List<Processor<? super Processor<? super PsiReference>>> takeCustomSearchActions() {
        return drain(actions);
    }
}
