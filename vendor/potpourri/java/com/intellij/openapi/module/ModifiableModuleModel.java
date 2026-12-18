package com.intellij.openapi.module;

import com.intellij.openapi.project.Project;
import java.io.IOException;
import java.nio.file.Path;

public interface ModifiableModuleModel {
    Module[] getModules();
    Module newModule(String filePath, String moduleType);
    default Module newModule(Path filePath, String moduleType) { return newModule(filePath.toString(), moduleType); }
    Module newNonPersistentModule(String name, String moduleType);
    Module loadModule(String filePath) throws IOException, ModuleWithNameAlreadyExists;
    default Module loadModule(Path path) throws IOException {
        try { return loadModule(path.toString()); }
        catch (ModuleWithNameAlreadyExists conflict) { throw new IOException(conflict); }
    }
    void disposeModule(Module module);
    Module findModuleByName(String name);
    void dispose();
    boolean isChanged();
    void commit();
    void renameModule(Module module, String newName) throws ModuleWithNameAlreadyExists;
    Module getModuleToBeRenamed(String newName);
    String getNewName(Module module);
    String getActualName(Module module);
    String[] getModuleGroupPath(Module module);
    boolean hasModuleGroups();
    void setModuleGroupPath(Module module, String[] path);
    Project getProject();
}
