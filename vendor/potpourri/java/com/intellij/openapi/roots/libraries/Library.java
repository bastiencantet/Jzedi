package com.intellij.openapi.roots.libraries;

import com.intellij.openapi.roots.OrderRootType;
import com.intellij.openapi.vfs.VirtualFile;

public interface Library {
    String getName();
    VirtualFile[] getFiles(OrderRootType type);
    String[] getUrls(OrderRootType type);
    ModifiableModel getModifiableModel();

    interface ModifiableModel {
        void addRoot(String url, OrderRootType type);
        void addRoot(VirtualFile file, OrderRootType type);
        boolean removeRoot(String url, OrderRootType type);
        void commit();
        void dispose();
    }
}
