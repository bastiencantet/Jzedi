package com.intellij.openapi.projectRoots;

import com.intellij.openapi.roots.RootProvider;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;

public interface Sdk extends UserDataHolder {
    SdkTypeId getSdkType();
    String getName();
    String getVersionString();
    String getHomePath();
    default VirtualFile getHomeDirectory() {
        var path = getHomePath();
        return path == null ? null : LocalFileSystem.getInstance().findFileByPath(path);
    }
    RootProvider getRootProvider();
    SdkModificator getSdkModificator();
    SdkAdditionalData getSdkAdditionalData();
    Sdk clone() throws CloneNotSupportedException;
}
