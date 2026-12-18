package com.intellij.psi.search;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class LocalSearchScope extends SearchScope {
    public static final LocalSearchScope EMPTY = new LocalSearchScope(new PsiElement[0]);
    private final List<PsiElement> roots;
    private final String name;
    private final boolean ignoreInjected;

    public LocalSearchScope(PsiElement element) { this(element, null); }
    public LocalSearchScope(PsiElement element, String name) { this(new PsiElement[]{element}, name); }
    public LocalSearchScope(PsiElement[] elements) { this(elements, null); }
    public LocalSearchScope(PsiElement[] elements, String name) { this(elements, name, false); }
    public LocalSearchScope(PsiElement[] elements, String name, boolean ignoreInjected) {
        roots = List.copyOf(new LinkedHashSet<>(Arrays.asList(elements)));
        this.name = name;
        this.ignoreInjected = ignoreInjected;
    }

    public boolean isIgnoreInjectedPsi() { return ignoreInjected; }
    @Override public String getDisplayName() { return name == null ? "Local scope" : name; }
    public PsiElement[] getScope() { return roots.toArray(PsiElement[]::new); }
    private static PsiFile file(PsiElement element) {
        return element instanceof PsiFile psi ? psi : element.getContainingFile();
    }
    public VirtualFile[] getVirtualFiles() {
        return roots.stream().filter(PsiElement::isValid).map(LocalSearchScope::file).filter(Objects::nonNull)
                .map(PsiFile::getVirtualFile).filter(Objects::nonNull).distinct().toArray(VirtualFile[]::new);
    }
    @Override public boolean contains(VirtualFile file) { return isInScope(file); }
    public boolean isInScope(VirtualFile file) { return Arrays.asList(getVirtualFiles()).contains(file); }
    public boolean containsRange(PsiFile target, TextRange range) {
        if (target == null || !target.isValid()) return false;
        for (var root : roots) {
            if (!root.isValid()) continue;
            var psi = file(root);
            if (psi == null || psi.getProject() != target.getProject()) continue;
            if ((psi == target || (psi.getVirtualFile() != null && psi.getVirtualFile().equals(target.getVirtualFile())))
                    && root.getTextRange().contains(range)) return true;
        }
        return false;
    }
    private LocalSearchScope filter(java.util.function.Predicate<PsiElement> test) {
        return new LocalSearchScope(roots.stream().filter(PsiElement::isValid).filter(test).toArray(PsiElement[]::new),
                name, ignoreInjected);
    }
    public LocalSearchScope intersectWith(LocalSearchScope other) {
        var result = new LinkedHashSet<PsiElement>();
        for (var root : roots) if (root.isValid() && other.containsRange(file(root), root.getTextRange())) result.add(root);
        for (var root : other.roots) if (root.isValid() && containsRange(file(root), root.getTextRange())) result.add(root);
        return new LocalSearchScope(result.toArray(PsiElement[]::new), null, ignoreInjected || other.ignoreInjected);
    }
    @Override public SearchScope intersectWith(SearchScope other) {
        if (other instanceof LocalSearchScope local) return intersectWith(local);
        return filter(root -> file(root) != null && file(root).getVirtualFile() != null && other.contains(file(root).getVirtualFile()));
    }
    public SearchScope union(LocalSearchScope other) {
        var result = new LinkedHashSet<>(roots);
        result.addAll(other.roots);
        return new LocalSearchScope(result.toArray(PsiElement[]::new), null, ignoreInjected && other.ignoreInjected);
    }
    @Override public SearchScope union(SearchScope other) {
        return other instanceof LocalSearchScope local ? union(local) : other.union(this);
    }
    public static LocalSearchScope getScopeRestrictedByFileTypes(LocalSearchScope scope, FileType... types) {
        var accepted = Set.copyOf(Arrays.asList(types));
        return scope.filter(root -> file(root) != null && accepted.contains(file(root).getFileType()));
    }
    @Override public boolean equals(Object obj) {
        return obj instanceof LocalSearchScope scope && ignoreInjected == scope.ignoreInjected && roots.equals(scope.roots);
    }
    @Override protected int calcHashCode() { return Objects.hash(roots, ignoreInjected); }
    @Override public String toString() { return getDisplayName() + roots; }
}
