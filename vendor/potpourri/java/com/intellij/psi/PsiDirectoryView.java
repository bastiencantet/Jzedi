package com.intellij.psi;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.ArrayList;

final class PsiDirectoryView extends UserDataHolderBase implements PsiDirectory {
    private final PsiManager manager;
    private final VirtualFile directory;

    PsiDirectoryView(PsiManager manager, VirtualFile directory) {
        this.manager = manager;
        this.directory = directory;
    }

    @Override public PsiManager getManager() { return manager; }
    @Override public Project getProject() { return manager.getProject(); }
    @Override public VirtualFile getVirtualFile() { return directory; }
    @Override public boolean isValid() { return potpourri.DiskSnapshot.permitsDirectory(getProject(), directory); }
    @Override public boolean isPhysical() { return isValid(); }
    @Override public String getName() { return directory.getName(); }
    @Override public Language getLanguage() { return Language.ANY; }
    @Override public PsiFile getContainingFile() { return null; }
    @Override public PsiDirectory getParent() { return isValid() ? manager.findDirectory(directory.getParent()) : null; }
    @Override public String getText() { return ""; }
    @Override public TextRange getTextRange() { return TextRange.EMPTY_RANGE; }
    @Override public int getTextLength() { return 0; }
    @Override public int getTextOffset() { return 0; }
    @Override public PsiElement findElementAt(int offset) { return null; }
    @Override public ASTNode getNode() { return null; }

    @Override public PsiElement[] getChildren() {
        if (!isValid()) return PsiElement.EMPTY_ARRAY;
        var children = new ArrayList<PsiElement>();
        processChildren(item -> children.add(item));
        return children.toArray(PsiElement.EMPTY_ARRAY);
    }

    @Override public boolean processChildren(com.intellij.psi.search.PsiElementProcessor<? super PsiFileSystemItem> processor) {
        if (!isValid()) return true;
        for (var child : directory.getChildren()) {
            var item = child.isDirectory() ? manager.findDirectory(child) : manager.findFile(child);
            if (item != null && !processor.execute(item)) return false;
        }
        return true;
    }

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
        var files = parent.getVirtualFile().getChildren();
        for (int i = 0; i < files.length; i++) {
            if (files[i] != directory) continue;
            for (int j = i + direction; j >= 0 && j < files.length; j += direction) {
                var sibling = files[j].isDirectory() ? manager.findDirectory(files[j]) : manager.findFile(files[j]);
                if (sibling != null) return sibling;
            }
            break;
        }
        return null;
    }

    @Override public PsiDirectory findSubdirectory(String name) { return isValid() ? PsiDirectory.super.findSubdirectory(name) : null; }
    @Override public PsiFile findFile(String name) { return isValid() ? PsiDirectory.super.findFile(name) : null; }
    @Override public void delete() { throw new UnsupportedOperationException("Directory PSI is read-only"); }
}
