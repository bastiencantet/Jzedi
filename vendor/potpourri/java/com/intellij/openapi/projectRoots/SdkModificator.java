package com.intellij.openapi.projectRoots;

import com.intellij.openapi.roots.OrderRootType;
import com.intellij.openapi.vfs.VirtualFile;

public interface SdkModificator {
    String getName();
    void setName(String name);
    String getHomePath();
    void setHomePath(String path);
    String getVersionString();
    void setVersionString(String version);
    SdkAdditionalData getSdkAdditionalData();
    void setSdkAdditionalData(SdkAdditionalData data);
    VirtualFile[] getRoots(OrderRootType type);
    void addRoot(VirtualFile root, OrderRootType type);
    void addRoot(String url, OrderRootType type);
    void removeRoot(VirtualFile root, OrderRootType type);
    void removeRoot(String url, OrderRootType type);
    void removeRoots(OrderRootType type);
    void removeAllRoots();
    void commitChanges();
    boolean isWritable();
}
