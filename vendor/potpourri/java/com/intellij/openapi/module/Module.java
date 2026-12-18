package com.intellij.openapi.module;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.ComponentManager;
import com.intellij.openapi.extensions.AreaInstance;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.messages.MessageBus;
import java.nio.file.Path;

public interface Module extends ComponentManager, AreaInstance {
    Module[] EMPTY_ARRAY = new Module[0];
    String ELEMENT_TYPE = "type";

    @Override default <T> T getService(Class<T> type) { return ApplicationManager.moduleService(type, this); }
    @Override default MessageBus getMessageBus() { return getProject().getMessageBus(); }
    default String getExternalProjectPath() { return null; }
    String getName();
    Project getProject();
    String getModuleFilePath();
    VirtualFile getModuleFile();
    @Override boolean isDisposed();

    default Path getModuleNioFile() {
        var path = getModuleFilePath();
        return path == null || path.isEmpty() ? null : Path.of(path);
    }

    default boolean isLoaded() { return !isDisposed(); }
    default void setOption(String key, String value) { throw new UnsupportedOperationException("The module options are read-only"); }
    default String getOptionValue(String key) { return null; }
    default String getModuleTypeName() { return getOptionValue(ELEMENT_TYPE); }
    default void setModuleType(String type) { setOption(ELEMENT_TYPE, type); }
    default boolean canStoreSettings() { return getModuleNioFile() != null; }

    default GlobalSearchScope getModuleScope() { return GlobalSearchScope.moduleScope(this); }
    default GlobalSearchScope getModuleScope(boolean tests) { return GlobalSearchScope.moduleScope(this, tests); }
    default GlobalSearchScope getModuleContentScope() { return GlobalSearchScope.moduleContentScope(this); }
    default GlobalSearchScope getModuleContentWithDependenciesScope() { return GlobalSearchScope.moduleContentWithDependenciesScope(this); }
    default GlobalSearchScope getModuleWithDependenciesScope() { return GlobalSearchScope.moduleWithDependenciesScope(this); }
    default GlobalSearchScope getModuleWithLibrariesScope() { return GlobalSearchScope.moduleWithLibrariesScope(this); }
    default GlobalSearchScope getModuleWithDependenciesAndLibrariesScope(boolean tests) {
        return GlobalSearchScope.moduleWithDependenciesAndLibrariesScope(this, tests);
    }
    default GlobalSearchScope getModuleWithDependentsScope() { return GlobalSearchScope.moduleWithDependentsScope(this); }
    default GlobalSearchScope getModuleTestsWithDependentsScope() { return GlobalSearchScope.moduleTestsWithDependentsScope(this); }
    default GlobalSearchScope getModuleRuntimeScope(boolean tests) { return GlobalSearchScope.moduleRuntimeScope(this, tests); }
    default GlobalSearchScope getModuleProductionSourceScope() { return GlobalSearchScope.moduleProductionSourceScope(this); }
    default GlobalSearchScope getModuleTestSourceScope() { return GlobalSearchScope.moduleTestSourceScope(this); }
}
