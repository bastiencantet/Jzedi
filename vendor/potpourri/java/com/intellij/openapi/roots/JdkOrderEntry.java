package com.intellij.openapi.roots;

import com.intellij.openapi.projectRoots.Sdk;

public interface JdkOrderEntry extends LibraryOrSdkOrderEntry {
    Sdk getJdk();
    String getJdkName();
}
