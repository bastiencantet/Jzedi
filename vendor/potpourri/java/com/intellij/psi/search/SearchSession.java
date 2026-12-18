package com.intellij.psi.search;

import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.util.List;

public final class SearchSession extends UserDataHolderBase {
    private final List<VirtualFile> files;
    public SearchSession() { this(new PsiElement[0]); }
    public SearchSession(PsiElement... elements) { files = List.of(new LocalSearchScope(elements).getVirtualFiles()); }
    public List<VirtualFile> getTargetVirtualFiles() { return files; }
}
