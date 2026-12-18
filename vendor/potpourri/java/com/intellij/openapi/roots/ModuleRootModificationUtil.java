package com.intellij.openapi.roots;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.libraries.Library;
import com.intellij.util.Consumer;
import java.util.Objects;

public final class ModuleRootModificationUtil {
    private ModuleRootModificationUtil() {}

    public static void updateModel(Module module, Consumer<? super ModifiableRootModel> operation) {
        Objects.requireNonNull(operation);
        ApplicationManager.getApplication().runWriteAction(() -> {
            var model = ModuleRootManager.getInstance(module).getModifiableModel();
            try {
                operation.consume(model);
                model.commit();
            } finally { model.dispose(); }
        });
    }

    public static void setModuleSdk(Module module, Sdk sdk) { updateModel(module, model -> model.setSdk(sdk)); }
    public static void setSdkInherited(Module module) { updateModel(module, ModifiableRootModel::inheritSdk); }

    public static void addDependency(Module module, Module dependency) {
        updateModel(module, model -> model.addModuleOrderEntry(dependency));
    }

    public static void addDependency(Module module, Module dependency, DependencyScope scope, boolean exported) {
        updateModel(module, model -> {
            var entry = model.addModuleOrderEntry(dependency);
            entry.setScope(scope);
            entry.setExported(exported);
        });
    }

    public static void addDependency(Module module, Library dependency, DependencyScope scope, boolean exported) {
        updateModel(module, model -> {
            var entry = model.addLibraryEntry(dependency);
            entry.setScope(scope);
            entry.setExported(exported);
        });
    }
}
