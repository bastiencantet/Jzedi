package com.intellij.ide.structureView.impl.common;

import com.intellij.ide.structureView.StructureViewExtension;
import com.intellij.ide.structureView.StructureViewTreeElement;
import com.intellij.ide.util.treeView.NodeDescriptorProvidingKey;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;

public abstract class PsiTreeElementBase<T extends PsiElement>
        implements StructureViewTreeElement, ItemPresentation, NodeDescriptorProvidingKey {
    private static final ExtensionPointName<StructureViewExtension> EXTENSIONS =
            new ExtensionPointName<>("com.intellij.lang.structureViewExtension", StructureViewExtension.class);
    private final T element;

    protected PsiTreeElementBase(T element) { this.element = Objects.requireNonNull(element); }

    @Override public ItemPresentation getPresentation() { return this; }
    @Override public Object getKey() { return element; }
    public final T getElement() { return element.isValid() ? element : null; }
    @Override public T getValue() { return getElement(); }
    @Override public Icon getIcon(boolean open) { return isValid() ? element.getIcon(0) : null; }
    public boolean isSearchInLocationString() { return true; }
    @Override public String toString() { return Objects.toString(getPresentableText(), ""); }
    public boolean isValid() { return element.isValid(); }
    public boolean isAllowExtensions() { return true; }
    public abstract Collection<StructureViewTreeElement> getChildrenBase();

    @Override public final StructureViewTreeElement[] getChildren() {
        return getChildrenWithoutCustomRegions().toArray(StructureViewTreeElement.EMPTY_ARRAY);
    }

    public final List<StructureViewTreeElement> getChildrenWithoutCustomRegions() {
        return isValid() ? mergeWithExtensions(element, getChildrenBase(), isAllowExtensions()) : List.of();
    }

    public static List<StructureViewTreeElement> mergeWithExtensions(PsiElement element,
            Collection<StructureViewTreeElement> children, boolean allowExtensions) {
        var result = new ArrayList<>(children);
        if (allowExtensions && element.isValid()) {
            for (var extension : EXTENSIONS.getExtensionList()) {
                if (!extension.getType().isInstance(element)) continue;
                var extra = new ArrayList<>(List.of(extension.getChildren(element)));
                extension.filterChildren(result, extra);
                result.addAll(extra);
            }
        }
        return List.copyOf(result);
    }

    @Override public boolean canNavigate() {
        if (!isValid()) return false;
        if (element instanceof Navigatable navigation && navigation.canNavigate()) return true;
        var file = element.getContainingFile();
        return file != null && file.getVirtualFile() != null && file.getProject() != null && !file.getProject().isDisposed();
    }

    @Override public boolean canNavigateToSource() { return canNavigate(); }

    @Override public void navigate(boolean requestFocus) {
        if (!canNavigate()) return;
        if (element instanceof Navigatable navigation && navigation.canNavigate()) navigation.navigate(requestFocus);
        else {
            var file = element.getContainingFile();
            new OpenFileDescriptor(file.getProject(), file.getVirtualFile(), element.getTextOffset()).navigate(requestFocus);
        }
    }

    @Override public boolean equals(Object other) {
        return other != null && other.getClass() == getClass() && element.equals(((PsiTreeElementBase<?>) other).element);
    }
    @Override public int hashCode() { return element.hashCode(); }
}
