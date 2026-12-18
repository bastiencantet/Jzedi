package com.intellij.psi.impl.source.resolve.reference;

import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.patterns.ElementPattern;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.PsiReferenceService;
import com.intellij.util.ProcessingContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public abstract class ReferenceProvidersRegistry {
    public static final PsiReferenceProvider NULL_REFERENCE_PROVIDER = new PsiReferenceProvider() {
        @Override public PsiReference[] getReferencesByElement(PsiElement element, ProcessingContext context) { return PsiReference.EMPTY_ARRAY; }
    };

    public static ReferenceProvidersRegistry getInstance() {
        return ApplicationManager.getApplication().getService(ApplicationRegistry.class);
    }
    public abstract PsiReferenceRegistrar getRegistrar(Language language);
    public abstract void unloadProvidersFor(Language language);
    protected abstract PsiReference[] doGetReferencesFromProviders(PsiElement element, PsiReferenceService.Hints hints);

    public static PsiReference[] getReferencesFromProviders(PsiElement element) {
        return getReferencesFromProviders(element, PsiReferenceService.Hints.NO_HINTS);
    }
    public static PsiReference[] getReferencesFromProviders(PsiElement element, PsiReferenceService.Hints hints) {
        return getInstance().doGetReferencesFromProviders(element, hints);
    }

    private record Registration(ElementPattern<?> pattern, PsiReferenceProvider provider, double priority) {}
    private record Candidate(PsiReference reference, double priority) {}
    private record Providers(List<PsiReferenceContributor> contributors, Registrar registrar) {}

    private static final class Registrar extends PsiReferenceRegistrar {
        private final List<Registration> registrations = new ArrayList<>();
        @Override public synchronized <T extends PsiElement> void registerReferenceProvider(ElementPattern<T> pattern,
                                                                                          PsiReferenceProvider provider,
                                                                                          double priority) {
            if (!Double.isFinite(priority)) throw new IllegalArgumentException("Reference priority must be finite");
            registrations.add(new Registration(Objects.requireNonNull(pattern), Objects.requireNonNull(provider), priority));
        }
        synchronized List<Registration> registrations() { return List.copyOf(registrations); }
    }

    private static final class ApplicationRegistry extends ReferenceProvidersRegistry {
        private final Map<Language, Providers> scoped = new IdentityHashMap<>();
        private final Map<Language, Registrar> initializing = new IdentityHashMap<>();

        @Override public synchronized PsiReferenceRegistrar getRegistrar(Language language) {
            var inProgress = initializing.get(language);
            if (inProgress != null) return inProgress;
            var contributors = PsiReferenceContributor.forLanguage(language);
            var existing = scoped.get(language);
            if (existing != null && existing.contributors().equals(contributors)) return existing.registrar();
            var registrar = new Registrar();
            initializing.put(language, registrar);
            try {
                for (var contributor : contributors) contributor.registerReferenceProviders(registrar);
                scoped.put(language, new Providers(contributors, registrar));
                return registrar;
            } finally { initializing.remove(language); }
        }

        @Override public synchronized void unloadProvidersFor(Language language) { scoped.remove(language); }

        @Override protected PsiReference[] doGetReferencesFromProviders(PsiElement element, PsiReferenceService.Hints hints) {
            if (!element.isValid()) return PsiReference.EMPTY_ARRAY;
            var registrar = (Registrar) getRegistrar(element.getLanguage());
            var matches = new ArrayList<Candidate>();
            for (var entry : registrar.registrations().stream()
                    .sorted(Comparator.comparingDouble(Registration::priority).reversed()).toList()) {
                ProgressManager.checkCanceled();
                var context = new ProcessingContext();
                if (!entry.provider().acceptsHints(element, hints) || !entry.pattern().accepts(element, context)) continue;
                for (var reference : entry.provider().getReferencesByElement(element, context)) {
                    if (reference == null || reference.getElement() != element) continue;
                    var range = reference.getRangeInElement();
                    if (range.getEndOffset() > element.getTextLength()
                            || hints.offsetInElement != null && !range.contains(hints.offsetInElement)) continue;
                    boolean covered = matches.stream().anyMatch(accepted -> accepted.priority() > entry.priority()
                            && accepted.reference().getRangeInElement().contains(range));
                    if (!covered) matches.add(new Candidate(reference, entry.priority()));
                }
            }
            return matches.stream().map(Candidate::reference).toArray(PsiReference[]::new);
        }
    }
}
