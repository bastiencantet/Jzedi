package com.intellij.openapi.roots;

import com.intellij.openapi.roots.libraries.Library;

public interface LibraryOrderEntry extends LibraryOrSdkOrderEntry, ExportableOrderEntry {
    Library getLibrary();
    boolean isModuleLevel();
    String getLibraryLevel();
    String getLibraryName();
}
