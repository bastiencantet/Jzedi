package com.intellij.lang;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.psi.PsiFile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

public class CompositeLanguage extends Language {
    protected CompositeLanguage(String id) { super(id); }
    protected CompositeLanguage(String id, String... mimeTypes) { super(id, mimeTypes); }
    protected CompositeLanguage(Language base, String id, String... mimeTypes) { super(base, id, mimeTypes); }

    public void registerLanguageExtension(LanguageFilter filter) { registry().add(this, Objects.requireNonNull(filter)); }
    public boolean unregisterLanguageExtension(LanguageFilter filter) { return registry().remove(this, filter); }

    public Language[] getLanguageExtensionsForFile(PsiFile file) {
        return registry().filters(this).stream().filter(filter -> filter.isRelevantForFile(file))
                .map(LanguageFilter::getLanguage).distinct().toArray(Language[]::new);
    }

    public LanguageFilter[] getLanguageExtensions() { return registry().filters(this).toArray(LanguageFilter[]::new); }

    private static Extensions registry() { return ApplicationManager.getApplication().getService(Extensions.class); }

    private static final class Extensions {
        private final IdentityHashMap<CompositeLanguage, List<LanguageFilter>> entries = new IdentityHashMap<>();

        synchronized void add(CompositeLanguage language, LanguageFilter value) {
            var filters = entries.computeIfAbsent(language, ignored -> new ArrayList<>());
            if (!filters.contains(value)) filters.add(value);
        }

        synchronized boolean remove(CompositeLanguage language, LanguageFilter filter) {
            var filters = entries.get(language);
            if (filters == null || !filters.remove(filter)) return false;
            if (filters.isEmpty()) entries.remove(language);
            return true;
        }

        synchronized List<LanguageFilter> filters(CompositeLanguage language) {
            return List.copyOf(entries.getOrDefault(language, List.of()));
        }
    }
}
