package com.intellij.codeInsight.completion;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageExtension;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.patterns.ElementPattern;
import com.intellij.psi.PsiElement;
import com.intellij.util.ProcessingContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class CompletionContributor {
    private static final LanguageExtension<CompletionContributor> CONTRIBUTORS =
            new LanguageExtension<>("com.intellij.completion.contributor", CompletionContributor.class) {
                @Override protected boolean includesAny() { return true; }
            };

    private record Registration(CompletionType type, ElementPattern<?> pattern,
                                CompletionProvider<CompletionParameters> provider) {}
    private final List<Registration> providers = new ArrayList<>();

    public final void extend(CompletionType type, ElementPattern<? extends PsiElement> pattern,
                             CompletionProvider<CompletionParameters> provider) {
        providers.add(new Registration(type, Objects.requireNonNull(pattern), Objects.requireNonNull(provider)));
    }

    public void fillCompletionVariants(CompletionParameters parameters, CompletionResultSet result) {
        runProviders(parameters.getCompletionType(), parameters, result);
        if (!result.isStopped()) runProviders(null, parameters, result);
    }

    private void runProviders(CompletionType type, CompletionParameters parameters, CompletionResultSet result) {
        for (var registration : providers) {
            if (registration.type() != type) continue;
            ProgressManager.checkCanceled();
            var context = new ProcessingContext();
            if (!registration.pattern().accepts(parameters.getPosition(), context)) continue;
            registration.provider().addCompletionVariants(parameters, context, result);
            if (result.isStopped()) break;
        }
    }

    public void beforeCompletion(CompletionInitializationContext context) {}
    public void duringCompletion(CompletionInitializationContext context) {}
    public String advertise(CompletionParameters parameters) { return null; }
    public String handleEmptyLookup(CompletionParameters parameters, Editor editor) { return null; }
    public boolean invokeAutoPopup(PsiElement position, char typed) { return false; }

    public static List<CompletionContributor> forParameters(CompletionParameters parameters) {
        return forLanguageHonorDumbness(parameters.getPosition().getLanguage(), parameters.getOriginalFile().getProject());
    }

    public static List<CompletionContributor> forLanguage(Language language) {
        return CONTRIBUTORS.allForLanguage(language);
    }

    public static List<CompletionContributor> forLanguageHonorDumbness(Language language, Project project) {
        var contributors = forLanguage(language);
        if (project == null || !DumbService.isDumb(project)) return contributors;
        return contributors.stream().filter(DumbAware.class::isInstance).toList();
    }

    /** Registers a contributor for Java hosts using the worker's existing language extension registry. */
    public static void registerContributor(Language language, CompletionContributor contributor, Disposable parent) {
        CONTRIBUTORS.addExplicitExtension(language, contributor);
        try {
            Disposer.register(parent, () -> CONTRIBUTORS.removeExplicitExtension(language, contributor));
        } catch (RuntimeException | Error failure) {
            CONTRIBUTORS.removeExplicitExtension(language, contributor);
            throw failure;
        }
    }
}
