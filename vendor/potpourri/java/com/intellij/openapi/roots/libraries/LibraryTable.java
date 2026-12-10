package com.intellij.openapi.roots.libraries;

public interface LibraryTable {
    String getTableLevel();
    Library[] getLibraries();
    Library getLibraryByName(String name);
    Library createLibrary(String name);
    void removeLibrary(Library library);
}
