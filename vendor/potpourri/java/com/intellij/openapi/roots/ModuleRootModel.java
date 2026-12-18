package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.vfs.VirtualFile;

public interface ModuleRootModel {
    Module getModule();
    ContentEntry[] getContentEntries();
    OrderEntry[] getOrderEntries();
    Sdk getSdk();
    boolean isSdkInherited();
    VirtualFile[] getContentRoots();
    String[] getContentRootUrls();
    VirtualFile[] getExcludeRoots();
    String[] getExcludeRootUrls();
    VirtualFile[] getSourceRoots();
    VirtualFile[] getSourceRoots(boolean includeTests);
    String[] getSourceRootUrls();
    String[] getSourceRootUrls(boolean includeTests);
    <R> R processOrder(RootPolicy<R> policy, R initial);
    OrderEnumerator orderEntries();
    String[] getDependencyModuleNames();
    Module[] getModuleDependencies();
    Module[] getModuleDependencies(boolean includeTests);
    <T> T getModuleExtension(Class<T> type);
}
