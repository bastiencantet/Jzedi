package com.intellij.openapi.roots;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.vfs.VirtualFile;

public interface RootProvider {
    String[] getUrls(OrderRootType type);
    VirtualFile[] getFiles(OrderRootType type);
    void addRootSetChangedListener(RootSetChangedListener listener);
    void addRootSetChangedListener(RootSetChangedListener listener, Disposable parent);
    void removeRootSetChangedListener(RootSetChangedListener listener);

    @FunctionalInterface
    interface RootSetChangedListener {
        void rootSetChanged(RootProvider provider);
    }
}
