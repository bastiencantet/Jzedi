package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.libraries.Library;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;

public interface ModifiableRootModel extends ModuleRootModel {
    Project getProject();
    ContentEntry addContentEntry(VirtualFile file);
    ContentEntry addContentEntry(String url);
    default ContentEntry addContentEntry(String url, boolean synthetic) { return addContentEntry(url); }
    void removeContentEntry(ContentEntry entry);
    void addOrderEntry(OrderEntry entry);
    LibraryOrderEntry addLibraryEntry(Library library);
    LibraryOrderEntry addInvalidLibrary(String name, String level);
    ModuleOrderEntry addModuleOrderEntry(Module module);
    ModuleOrderEntry addInvalidModuleEntry(String name);
    ModuleOrderEntry findModuleOrderEntry(Module module);
    LibraryOrderEntry findLibraryOrderEntry(Library library);
    void removeOrderEntry(OrderEntry entry);
    void rearrangeOrderEntries(OrderEntry[] entries);
    void clear();
    void commit();
    void dispose();
    void setSdk(Sdk sdk);
    void setInvalidSdk(String name, String type);
    void inheritSdk();
    boolean isChanged();
    boolean isWritable();
    String getSdkName();
    boolean isDisposed();

    default void addLibraryEntries(List<Library> libraries, DependencyScope scope, boolean exported) {
        for (var library : libraries) {
            var entry = addLibraryEntry(library);
            entry.setScope(scope);
            entry.setExported(exported);
        }
    }

    default void addModuleEntries(List<Module> modules, DependencyScope scope, boolean exported) {
        for (var module : modules) {
            var entry = addModuleOrderEntry(module);
            entry.setScope(scope);
            entry.setExported(exported);
        }
    }
}
