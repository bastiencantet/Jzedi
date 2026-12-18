package com.intellij.lang.injection;

import com.intellij.injected.editor.DocumentWindow;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import java.util.List;
import java.util.Objects;

public abstract class InjectedLanguageManager {
    public static final Key<Boolean> FRANKENSTEIN_INJECTION = Key.create("bridge.injection.frankenstein");
    public static final Key<Boolean> LENIENT_INSPECTIONS = Key.create("bridge.injection.lenient");

    public static InjectedLanguageManager getInstance(Project project) {
        Objects.requireNonNull(project);
        var current = potpourri.WindowPool.currentWindowProject();
        if (project.isDisposed() || current != null && current != project)
            throw new IllegalStateException("The injection project is closed or belongs to another worker");
        return project.getService(ScopedInjectionManager.class);
    }

    public abstract PsiLanguageInjectionHost getInjectionHost(FileViewProvider provider);
    public abstract PsiLanguageInjectionHost getInjectionHost(PsiElement element);
    public abstract TextRange injectedToHost(PsiElement element, TextRange range);
    public abstract int injectedToHost(PsiElement element, int offset);
    public abstract int injectedToHost(PsiElement element, int offset, boolean minHostOffset);
    public abstract void registerMultiHostInjector(MultiHostInjector injector, com.intellij.openapi.Disposable parent);
    public abstract String getUnescapedText(PsiElement element);
    public int mapInjectedOffsetToUnescaped(PsiFile file, int offset) { return offset; }
    public int mapUnescapedOffsetToInjected(PsiFile file, int offset) { return offset; }
    public abstract List<TextRange> intersectWithAllEditableFragments(PsiFile file, TextRange range);
    public boolean isInjectedFragment(PsiFile file) { return file != null && isInjectedViewProvider(file.getViewProvider()); }
    public abstract boolean isInjectedViewProvider(FileViewProvider provider);
    public abstract PsiElement findInjectedElementAt(PsiFile file, int hostOffset);
    public abstract List<Pair<PsiElement, TextRange>> getInjectedPsiFiles(PsiElement host);
    public boolean hasInjections(PsiElement host) { return getInjectedPsiFiles(host) != null; }
    public abstract void dropFileCaches(PsiFile file);
    public abstract PsiFile getTopLevelFile(PsiElement element);
    public abstract List<DocumentWindow> getCachedInjectedDocumentsInRange(PsiFile file, TextRange range);
    public abstract void enumerate(PsiElement context, PsiLanguageInjectionHost.InjectedPsiVisitor visitor);
    public abstract void enumerateEx(PsiElement context, PsiFile file, boolean probeUp,
            PsiLanguageInjectionHost.InjectedPsiVisitor visitor);
    public abstract List<TextRange> getNonEditableFragments(DocumentWindow window);
    public abstract boolean mightHaveInjectedFragmentAtOffset(Document document, int offset);
    public abstract DocumentWindow freezeWindow(DocumentWindow window);
    public abstract boolean shouldInspectionsBeLenient(PsiElement element);
    public abstract boolean isFrankensteinInjection(PsiElement element);
}
