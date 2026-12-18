package com.intellij.openapi.module;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootAccess;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class ModuleUtilCore {
    public static final Key<Module> KEY_MODULE = Key.create("module");
    protected ModuleUtilCore() {}

    public static boolean projectContainsFile(Project project, VirtualFile file, boolean libraryElement) {
        if (!ProjectRootAccess.owns(project)) return false;
        var index = ProjectFileIndex.getInstance(project);
        return libraryElement ? index.isInLibrary(file) : index.isInContent(file);
    }

    public static String getModuleNameInReadAction(Module module) {
        return ApplicationManager.getApplication().runReadAction((com.intellij.openapi.util.Computable<String>) module::getName);
    }

    public static boolean isModuleDisposed(PsiElement element) {
        if (element == null || !element.isValid()) return true;
        var project = element.getProject();
        if (project == null || !ProjectRootAccess.owns(project)) return true;
        var tagged = element.getUserData(KEY_MODULE);
        return tagged != null && tagged.isDisposed();
    }

    public static Module findModuleForPsiElement(PsiElement element) {
        if (element == null || !element.isValid()) return null;
        var project = element.getProject();
        if (!ProjectRootAccess.owns(project)) return null;
        var module = element.getUserData(KEY_MODULE);
        if (belongs(module, project)) return module;
        return findModuleForFile(element.getContainingFile());
    }

    public static Module findModuleForFile(PsiFile file) {
        if (file == null || !file.isValid() || !ProjectRootAccess.owns(file.getProject())) return null;
        var project = file.getProject();
        var tagged = file.getUserData(KEY_MODULE);
        if (belongs(tagged, project)) return tagged;
        return findModuleForFile(file.getVirtualFile(), project);
    }

    private static boolean belongs(Module module, Project project) {
        return module != null && !module.isDisposed() && module.getProject() == project
                && ModuleManager.getInstance(project).findModuleByName(module.getName()) == module;
    }

    public static Module findModuleForFile(VirtualFile file, Project project) {
        var modules = findModulesForFile(file, project);
        return modules.isEmpty() ? null : modules.iterator().next();
    }

    public static Set<Module> findModulesForFile(VirtualFile file, Project project) {
        if (file == null || !file.isValid() || !ProjectRootAccess.owns(project)) return Set.of();
        var index = ProjectFileIndex.getInstance(project);
        var modules = index.getModulesForFile(file, true);
        if (!modules.isEmpty() || file.isInLocalFileSystem() || !PsiDocumentManager.ownsOpenFile(project, file)) return modules;
        try {
            var path = file.toNioPath();
            if (!path.isAbsolute()) return modules;
            var local = VirtualFileManager.getInstance().findFileByNioPath(path);
            return local == null ? modules : index.getModulesForFile(local, true);
        } catch (InvalidPathException | UnsupportedOperationException inaccessible) {
            return modules;
        }
    }

    public static void getDependencies(Module module, Set<? super Module> result) {
        if (module == null || module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) return;
        Collections.addAll(result, ModuleRootManager.getInstance(module).getDependencies());
    }

    public static void collectModulesDependsOn(Module module, Set<? super Module> result) {
        if (module == null || module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) return;
        var pending = new ArrayDeque<Module>();
        var seen = new LinkedHashSet<Module>();
        pending.push(module);
        while (!pending.isEmpty()) {
            var item = pending.pop();
            if (!seen.add(item)) continue;
            if (item != module) result.add(item);
            for (var dependency : ModuleRootManager.getInstance(item).getDependencies()) pending.addLast(dependency);
        }
    }

    public static List<Module> getAllDependentModules(Module module) {
        var result = new ArrayList<Module>();
        visitMeAndDependentModules(module, item -> {
            if (item != module) result.add(item);
            return true;
        });
        return List.copyOf(result);
    }

    public static boolean visitMeAndDependentModules(Module module, ModuleVisitor visitor) {
        if (module == null || module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) return true;
        var manager = ModuleManager.getInstance(module.getProject());
        var pending = new ArrayDeque<Module>();
        var seen = new LinkedHashSet<Module>();
        pending.add(module);
        while (!pending.isEmpty()) {
            var next = pending.removeFirst();
            if (!seen.add(next)) continue;
            if (!visitor.visit(next)) return false;
            pending.addAll(manager.getModuleDependentModules(next));
        }
        return true;
    }

    public static boolean moduleContainsFile(Module module, VirtualFile file, boolean libraryElement) {
        if (module == null || module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) return false;
        var index = ModuleRootManager.getInstance(module).getFileIndex();
        if (!libraryElement) return index.isInContent(file);
        return index.getOrderEntriesForFile(file).stream().anyMatch(com.intellij.openapi.roots.LibraryOrSdkOrderEntry.class::isInstance);
    }

    public static boolean isModuleFile(Module module, VirtualFile file) {
        return module != null && !module.isDisposed() && file != null && file.equals(module.getModuleFile());
    }

    public static boolean isModuleDir(Module module, VirtualFile file) {
        return module != null && !module.isDisposed() && file != null && file.isDirectory()
                && java.util.Arrays.asList(ModuleRootManager.getInstance(module).getContentRoots()).contains(file);
    }

    public static String getModuleDirPath(Module module) {
        var path = module.getModuleNioFile();
        if (path != null && path.getParent() != null) return path.getParent().toString();
        return module.getExternalProjectPath();
    }

    @FunctionalInterface
    public interface ModuleVisitor {
        boolean visit(Module module);
    }
}
