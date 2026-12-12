package com.intellij.execution;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.util.Iterator;

public abstract class Location<E extends PsiElement> {
    public static final DataKey<Location<?>> DATA_KEY = DataKey.create("Location");
    public static final DataKey<Location<?>[]> DATA_KEYS = DataKey.create("LocationArray");

    public abstract E getPsiElement();
    public abstract Project getProject();
    public abstract Module getModule();
    public abstract <T extends PsiElement> Iterator<Location<T>> getAncestors(Class<T> type, boolean strict);

    public VirtualFile getVirtualFile() {
        var file = getPsiElement().getContainingFile();
        return file == null ? null : file.getVirtualFile();
    }
}
