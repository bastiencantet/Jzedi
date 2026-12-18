package com.intellij.psi.search.searches;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.DumbAwareSearchParameters;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootAccess;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.search.*;
import com.intellij.util.AbstractQuery;
import com.intellij.util.PairProcessor;
import com.intellij.util.Processor;
import com.intellij.util.Query;
import com.intellij.util.QueryExecutor;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

public final class ReferencesSearch extends ExtensibleQueryFactory<PsiReference,ReferencesSearch.SearchParameters> {
    public static final ExtensionPointName<QueryExecutor<PsiReference,SearchParameters>> EP_NAME =
            ExtensionPointName.create("com.intellij.referencesSearch");
    private ReferencesSearch() { super(EP_NAME); }

    public static class SearchParameters implements DumbAwareSearchParameters,
            com.intellij.model.search.SearchParameters<PsiReference> {
        private final PsiElement target;
        private final SearchScope scope;
        private final boolean ignore;
        private final SearchRequestCollector optimizer;
        private final boolean shared;
        private final Object owner = ApplicationManager.getApplication();
        public SearchParameters(PsiElement target, SearchScope scope, boolean ignore) {
            this(target, scope, ignore, null);
        }
        public SearchParameters(PsiElement target, SearchScope scope, boolean ignore, SearchRequestCollector optimizer) {
            this.target = target;
            this.scope = scope;
            this.ignore = ignore;
            shared = optimizer != null;
            this.optimizer = shared ? optimizer : new SearchRequestCollector(new SearchSession(target));
        }
        @Override public final boolean areValid() { return isQueryValid(); }
        @Override public boolean isQueryValid() {
            return owner == ApplicationManager.getApplication() && target.isValid() && ProjectRootAccess.owns(getProject())
                    && (!(scope instanceof GlobalSearchScope global) || global.getProject() == null
                            || global.getProject() == getProject());
        }
        @Override public Project getProject() { return target.getProject(); }
        public PsiElement getElementToSearch() { return target; }
        public SearchScope getScopeDeterminedByUser() { return scope; }
        public boolean isIgnoreAccessScope() { return ignore; }
        public SearchRequestCollector getOptimizer() { return optimizer; }
        public SearchScope getEffectiveSearchScope() { return ignore ? scope : scope.intersectWith(target.getUseScope()); }
    }

    public static Query<PsiReference> search(PsiElement target) {
        return search(target, GlobalSearchScope.allScope(target.getProject()));
    }
    public static Query<PsiReference> search(PsiElement target, SearchScope scope) { return search(target, scope, false); }
    public static Query<PsiReference> search(PsiElement target, SearchScope scope, boolean ignore) {
        return search(new SearchParameters(target, scope, ignore));
    }

    private record Match(Object file, TextRange range) {}

    public static Query<PsiReference> search(SearchParameters parameters) {
        return AbstractQuery.from(out -> {
            if (!parameters.areValid()) return true;
            var target = parameters.getElementToSearch();
            var project = parameters.getProject();
            var scope = parameters.getEffectiveSearchScope();
            if (scope == GlobalSearchScope.EMPTY_SCOPE) return true;
            Set<Match> matches = new HashSet<>();
            Processor<PsiReference> emit = reference -> {
                var source = reference.getElement();
                if (!source.isValid() || source.getProject() != project) return true;
                var file = source instanceof PsiFile f ? f : source.getContainingFile();
                if (file == null || !file.isValid()) return true;
                var range = reference.getAbsoluteRange();
                var virtual = file.getVirtualFile();
                if (scope instanceof LocalSearchScope local ? !local.containsRange(file, range)
                        : virtual == null || !scope.contains(virtual)) return true;
                var match = new Match(virtual == null ? file : virtual, range);
                return !matches.add(match) || out.process(reference);
            };
            for (var executor : EP_NAME.getExtensionList()) {
                ProgressManager.checkCanceled();
                if (!executor.execute(parameters, emit)) return false;
            }
            if (!parameters.shared && !drain(parameters.getOptimizer(), project, scope, emit)) return false;
            var service = PsiReferenceService.getService();
            var hints = new PsiReferenceService.Hints(target, null);
            return traverse(project, scope, element -> {
                for (var ref : service.getReferences(element, hints)) {
                    if (ref.isReferenceTo(target) && !emit.process(ref)) return false;
                }
                return true;
            });
        });
    }

    public static void searchOptimized(PsiElement target, SearchScope scope, boolean ignore,
                                       SearchRequestCollector collector, Processor<? super PsiReference> out) {
        searchOptimized(target, scope, ignore, collector, false, (ref, nested) -> out.process(ref));
    }
    public static void searchOptimized(PsiElement target, SearchScope scope, boolean ignore, SearchRequestCollector collector,
                                       boolean read, PairProcessor<? super PsiReference, ? super SearchRequestCollector> out) {
        var nested = new SearchRequestCollector(collector.getSearchSession());
        collector.searchQuery(new QuerySearchRequest(search(new SearchParameters(target, scope, ignore, nested)),
                nested, read, out));
    }

    private static boolean drain(SearchRequestCollector collector, Project project, SearchScope scope,
                                 Processor<PsiReference> emit) {
        var pending = new ArrayDeque<SearchRequestCollector>();
        pending.add(collector);
        int processed = 0;
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            if (++processed > 1024) throw IndexNotReadyException.create("Too many nested search requests");
            var next = pending.remove();
            var queries = next.takeQueryRequests();
            var custom = next.takeCustomSearchActions();
            var words = next.takeSearchRequests();
            for (var query : queries) {
                if (!query.runQuery()) return false;
                pending.add(query.collector);
            }
            for (var action : custom) if (!action.process(emit)) return false;
            for (var request : words) {
                if (!traverse(project, scope.intersectWith(request.searchScope),
                        element -> occurrences(element, request, emit))) return false;
            }
            if (!queries.isEmpty() || !custom.isEmpty() || !words.isEmpty()) pending.add(next);
        }
        return true;
    }

    private static boolean occurrences(PsiElement element, PsiSearchRequest request, Processor<PsiReference> emit) {
        short context = element instanceof PsiComment ? UsageSearchContext.IN_COMMENTS
                : element instanceof PsiLiteralValue ? UsageSearchContext.IN_STRINGS : UsageSearchContext.IN_CODE;
        if ((request.searchContext & context) == 0) return true;
        String text = element.getText();
        int length = request.word.length();
        for (int i = 0; i <= text.length() - length; i++) {
            if (text.regionMatches(!request.caseSensitive, i, request.word, 0, length)
                    && !request.processor.processTextOccurrence(element, i, emit)) return false;
        }
        return true;
    }

    private static boolean traverse(Project project, SearchScope scope, Processor<PsiElement> visit) {
        if (scope instanceof LocalSearchScope local) {
            for (var root : local.getScope()) if (!walk(project, root, visit)) return false;
            return true;
        }
        if (!(scope instanceof GlobalSearchScope global) || global == GlobalSearchScope.EMPTY_SCOPE) return true;
        if (global.getProject() != project) return true;
        var manager = PsiManager.getInstance(project);
        return FilenameIndex.processLocalEntries(global, false, path -> true, file -> {
            var psi = manager.findFile(file);
            return psi == null || walk(project, psi, visit);
        });
    }
    private static boolean walk(Project project, PsiElement root, Processor<PsiElement> visit) {
        var pending = new ArrayDeque<PsiElement>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<PsiElement,Boolean>());
        pending.push(root);
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var element = pending.pop();
            if (!seen.add(element) || !element.isValid() || element.getProject() != project) continue;
            if (seen.size() > 100000) throw IndexNotReadyException.create("PSI traversal limit reached");
            if (!visit.process(element)) return false;
            var children = element.getChildren();
            for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
        }
        return true;
    }
}
