package com.intellij.psi.impl;

import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.project.Project;
import com.intellij.pom.Navigatable;
import com.intellij.psi.NavigatablePsiElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiInvalidElementAccessException;
import com.intellij.psi.PsiManager;
import com.intellij.util.IncorrectOperationException;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Objects;

/** Parent-backed PSI behavior for plugin elements without a platform parser. */
public abstract class PsiElementBase extends ElementBase implements NavigatablePsiElement, Cloneable {
    @Override public PsiElement getFirstChild() {
        var children = getChildren();
        return children.length == 0 ? null : children[0];
    }
    @Override public PsiElement getLastChild() {
        var children = getChildren();
        return children.length == 0 ? null : children[children.length - 1];
    }
    @Override public PsiElement getNextSibling() { return sibling(1); }
    @Override public PsiElement getPrevSibling() { return sibling(-1); }
    private PsiElement sibling(int direction) {
        var parent = getParent();
        if (parent == null) return null;
        var siblings = parent.getChildren();
        for (int i = 0; i < siblings.length; i++) {
            int target = i + direction;
            if (siblings[i] == this && target >= 0 && target < siblings.length) return siblings[target];
        }
        return null;
    }

    @Override public PsiFile getContainingFile() {
        var parent = getParent();
        return parent == null ? null : parent.getContainingFile();
    }
    @Override public PsiManager getManager() {
        var parent = getParent();
        return parent == null ? null : parent.getManager();
    }
    @Override public Project getProject() {
        var manager = getManager();
        if (manager == null) throw new PsiInvalidElementAccessException(this);
        return manager.getProject();
    }
    @Override public boolean isValid() {
        var parent = getParent();
        return parent != null && parent != this && parent.isValid();
    }
    @Override public boolean isWritable() {
        var parent = getParent();
        return parent != null && parent.isWritable();
    }
    @Override public boolean isPhysical() {
        var parent = getParent();
        return parent != null && parent.isPhysical();
    }
    @Override public String getName() { return null; }
    @Override public ItemPresentation getPresentation() { return null; }

    private Navigatable target() {
        var target = getNavigationElement();
        return target != this && target instanceof Navigatable navigation ? navigation : null;
    }
    @Override public boolean canNavigate() {
        var navigation = target();
        return navigation != null && navigation.canNavigate();
    }
    @Override public boolean canNavigateToSource() {
        var navigation = target();
        return navigation != null && navigation.canNavigateToSource();
    }
    @Override public void navigate(boolean requestFocus) {
        var navigation = target();
        if (navigation == null || !navigation.canNavigate()) throw new IncorrectOperationException("No navigation target");
        navigation.navigate(requestFocus);
    }

    public PsiElement copy() { return (PsiElement) clone(); }
    @Override public void delete() { throw new IncorrectOperationException("Synthetic elements cannot be deleted"); }
    protected <T> T notNullChild(T child) { return Objects.requireNonNull(child, "Missing PSI child"); }
    protected <T> T findChildByClass(Class<T> type) {
        for (var child : getChildren()) if (type.isInstance(child)) return type.cast(child);
        return null;
    }
    protected <T> T findNotNullChildByClass(Class<T> type) { return notNullChild(findChildByClass(type)); }
    @SuppressWarnings("unchecked")
    protected <T> T[] findChildrenByClass(Class<T> type) {
        var result = new ArrayList<T>();
        for (var child : getChildren()) if (type.isInstance(child)) result.add(type.cast(child));
        return result.toArray((T[]) Array.newInstance(type, result.size()));
    }
}
