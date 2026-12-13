package com.intellij.psi.search;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;

public class DelegatingGlobalSearchScope extends GlobalSearchScope {
    protected final GlobalSearchScope myBaseScope;
    private final List<?> equality;

    public DelegatingGlobalSearchScope(GlobalSearchScope scope) {
        this(scope.getProject(), scope);
    }

    public DelegatingGlobalSearchScope(GlobalSearchScope scope, Object... equality) {
        super(scope.getProject());
        myBaseScope = scope;
        this.equality = Arrays.asList(equality.clone());
    }

    public DelegatingGlobalSearchScope(Project project, GlobalSearchScope scope) {
        super(project);
        myBaseScope = Objects.requireNonNull(scope);
        equality = List.of();
    }

    /** For subclasses that supply the delegate lazily. */
    protected DelegatingGlobalSearchScope(Project project) {
        super(project);
        myBaseScope = null;
        equality = List.of();
    }

    public GlobalSearchScope getDelegate() {
        return Objects.requireNonNull(myBaseScope, "A lazy scope must provide its own delegate");
    }

    public GlobalSearchScope unwrap() {
        var scope = getDelegate();
        return scope instanceof DelegatingGlobalSearchScope wrapped ? wrapped.unwrap() : scope;
    }

    @Override public boolean contains(VirtualFile file) { return getDelegate().contains(file); }
    @Override public int compare(VirtualFile left, VirtualFile right) { return getDelegate().compare(left, right); }
    @Override public boolean isSearchInModuleContent(Module module) {
        return getDelegate().isSearchInModuleContent(module);
    }
    @Override public boolean isSearchInModuleContent(Module module, boolean testSources) {
        return getDelegate().isSearchInModuleContent(module, testSources);
    }
    @Override public boolean isSearchInLibraries() { return getDelegate().isSearchInLibraries(); }
    @Override public String getDisplayName() { return getDelegate().getDisplayName(); }
    @Override public Icon getIcon() { return getDelegate().getIcon(); }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (other == null || getClass() != other.getClass()) return false;
        var scope = (DelegatingGlobalSearchScope) other;
        return getDelegate().equals(scope.getDelegate()) && equality.equals(scope.equality);
    }

    @Override public int calcHashCode() { return 31 * getDelegate().calcHashCode() + equality.hashCode(); }
    @Override public String toString() { return getClass().getName() + "[" + getDelegate() + "]"; }
}
