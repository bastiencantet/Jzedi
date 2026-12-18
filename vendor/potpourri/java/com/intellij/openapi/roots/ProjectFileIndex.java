package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileFilter;
import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public interface ProjectFileIndex extends FileIndex {
    static ProjectFileIndex getInstance(Project project) { return project.getService(LocalIndex.class); }

    boolean isInProject(VirtualFile file);
    boolean isInProjectOrExcluded(VirtualFile file);
    Module getModuleForFile(VirtualFile file);
    Module getModuleForFile(VirtualFile file, boolean honorExclusion);
    Set<Module> getModulesForFile(VirtualFile file, boolean honorExclusion);
    List<OrderEntry> getOrderEntriesForFile(VirtualFile file);
    VirtualFile getClassRootForFile(VirtualFile file);
    VirtualFile getSourceRootForFile(VirtualFile file);
    VirtualFile getContentRootForFile(VirtualFile file);
    VirtualFile getContentRootForFile(VirtualFile file, boolean honorExclusion);
    String getPackageNameByDirectory(VirtualFile directory);
    boolean isLibraryClassFile(VirtualFile file);
    boolean isInLibrary(VirtualFile file);
    boolean isInLibraryClasses(VirtualFile file);
    boolean isInLibrarySource(VirtualFile file);
    boolean isInSource(VirtualFile file);
    boolean isExcluded(VirtualFile file);
    boolean isUnderIgnored(VirtualFile file);

    final class LocalIndex implements ProjectFileIndex {
        private record Match(Module module, ContentEntry entry, VirtualFile root, boolean excluded) {}
        private record SourceMatch(SourceFolder source, VirtualFile root) {}

        private final Project project;
        private LocalIndex(Project project) { this.project = project; }

        @Override public boolean isInContent(VirtualFile file) { return getContentRootForFile(file) != null; }
        @Override public boolean isInProject(VirtualFile file) { return isInContent(file) || isInLibrary(file); }
        @Override public boolean isInProjectOrExcluded(VirtualFile file) {
            return getContentRootForFile(file, false) != null || isInLibrary(file);
        }

        @Override public boolean isInSourceContent(VirtualFile file) {
            var match = firstMatch(file, true);
            if (match == null) return false;
            if (source(match, file) != null) return true;
            return ModuleManager.isWorkspaceModule(match.module) && !ModuleRootManager.getInstance(match.module).hasExplicitContentModel()
                    && !file.isDirectory();
        }

        @Override public boolean isInTestSourceContent(VirtualFile file) {
            var match = firstMatch(file, true);
            var source = match == null ? null : source(match, file);
            return source != null && source.source.isTestSource();
        }

        @Override public boolean isInSource(VirtualFile file) { return isInSourceContent(file) || isInLibrarySource(file); }
        @Override public boolean isInLibrary(VirtualFile file) { return isInLibraryClasses(file) || isInLibrarySource(file); }
        @Override public boolean isInLibraryClasses(VirtualFile file) { return getClassRootForFile(file) != null; }
        @Override public boolean isInLibrarySource(VirtualFile file) { return libraryRoot(file, OrderRootType.SOURCES) != null; }
        @Override public boolean isLibraryClassFile(VirtualFile file) {
            return file != null && !file.isDirectory() && "class".equals(file.getExtension()) && isInLibraryClasses(file);
        }

        @Override public boolean isExcluded(VirtualFile file) {
            return firstMatch(file, false) != null && firstMatch(file, true) == null;
        }
        @Override public boolean isUnderIgnored(VirtualFile file) { return false; }

        @Override public Module getModuleForFile(VirtualFile file) { return getModuleForFile(file, true); }
        @Override public Module getModuleForFile(VirtualFile file, boolean honorExclusion) {
            var match = firstMatch(file, honorExclusion);
            return match == null ? null : match.module;
        }

        @Override public Set<Module> getModulesForFile(VirtualFile file, boolean honorExclusion) {
            var modules = new LinkedHashSet<Module>();
            for (var match : matches(file)) if (!honorExclusion || !match.excluded) modules.add(match.module);
            return Collections.unmodifiableSet(modules);
        }

        @Override public VirtualFile getContentRootForFile(VirtualFile file) { return getContentRootForFile(file, true); }
        @Override public VirtualFile getContentRootForFile(VirtualFile file, boolean honorExclusion) {
            var match = firstMatch(file, honorExclusion);
            return match == null ? null : match.root;
        }

        @Override public VirtualFile getClassRootForFile(VirtualFile file) { return libraryRoot(file, OrderRootType.CLASSES); }

        @Override public VirtualFile getSourceRootForFile(VirtualFile file) {
            var match = firstMatch(file, true);
            var source = match == null ? null : source(match, file);
            return source != null ? source.root : libraryRoot(file, OrderRootType.SOURCES);
        }

        @Override public String getPackageNameByDirectory(VirtualFile directory) {
            if (directory == null || !directory.isDirectory()) return null;
            var match = firstMatch(directory, true);
            var source = match == null ? null : source(match, directory);
            if (source == null) return null;
            try {
                String relative = source.root.toNioPath().relativize(directory.toNioPath()).toString()
                        .replace(java.io.File.separatorChar, '.');
                String base = source.source.getPackagePrefix();
                return relative.isEmpty() ? base : base.isEmpty() ? relative : base + "." + relative;
            } catch (IllegalArgumentException | UnsupportedOperationException failure) {
                return null;
            }
        }

        @Override public List<OrderEntry> getOrderEntriesForFile(VirtualFile file) {
            if (file == null || !file.isValid() || !ProjectRootAccess.owns(project)) return List.of();
            var result = new ArrayList<OrderEntry>();
            var modules = getModulesForFile(file, true);
            for (var module : ModuleManager.getInstance(project).getModules()) {
                for (var entry : ModuleRootManager.getInstance(module).getOrderEntries()) {
                    if (entry instanceof ModuleSourceOrderEntry && modules.contains(module)) result.add(entry);
                    else if (entry instanceof LibraryOrSdkOrderEntry && orderContains(entry, file)) result.add(entry);
                    else if (entry instanceof ModuleOrderEntry dependency && modules.contains(dependency.getModule())) result.add(entry);
                }
            }
            return List.copyOf(result);
        }

        private boolean orderContains(OrderEntry entry, VirtualFile file) {
            for (var type : List.of(OrderRootType.CLASSES, OrderRootType.SOURCES)) {
                for (var root : entry.getFiles(type)) if (ProjectRootAccess.contains(root, file)) return true;
            }
            return false;
        }

        @Override public boolean iterateContent(ContentIterator iterator, VirtualFileFilter filter) {
            if (!ProjectRootAccess.owns(project)) return true;
            return ProjectRootAccess.iterate(List.of(ProjectRootManager.getInstance(project).getContentRoots()), iterator, filter, this::isInContent);
        }

        @Override public boolean iterateContentUnderDirectory(VirtualFile directory, ContentIterator iterator, VirtualFileFilter filter) {
            if (directory == null || !directory.isDirectory() || !isInContent(directory)) return true;
            return ProjectRootAccess.iterate(List.of(directory), iterator, filter, this::isInContent);
        }

        private Match firstMatch(VirtualFile file, boolean honorExclusion) {
            for (var match : matches(file)) if (!honorExclusion || !match.excluded) return match;
            return null;
        }

        /** An inner content root controls membership before its enclosing workspace root. */
        private List<Match> matches(VirtualFile file) {
            if (file == null || !file.isValid() || !ProjectRootAccess.owns(project)) return List.of();
            int longest = -1;
            var matches = new ArrayList<Match>();
            for (var module : ModuleManager.getInstance(project).getModules()) {
                for (var entry : ModuleRootManager.getInstance(module).getContentEntries()) {
                    var root = entry.getFile();
                    if (root == null || !ProjectRootAccess.contains(root, file)) continue;
                    int length = root.getPath().length();
                    if (length < longest) continue;
                    if (length > longest) { matches.clear(); longest = length; }
                    matches.add(new Match(module, entry, root, excluded(entry, file)));
                }
            }
            return matches;
        }

        private static boolean excluded(ContentEntry entry, VirtualFile file) {
            for (var folder : entry.getExcludeFolders()) {
                var excluded = folder.getFile();
                if (ProjectRootAccess.contains(excluded, file)) return true;
            }
            for (String pattern : entry.getExcludePatterns()) {
                try {
                    var matcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
                    var path = entry.getFile().toNioPath().relativize(file.toNioPath());
                    if (matcher.matches(path)) return true;
                    for (Path segment : path) if (matcher.matches(segment)) return true;
                } catch (InvalidPathException | UnsupportedOperationException inaccessible) {
                    // A non-local file can lack a path for glob matching.
                }
            }
            return false;
        }

        private SourceMatch source(Match match, VirtualFile file) {
            SourceMatch nearest = null;
            for (var folder : match.entry.getSourceFolders()) {
                var candidate = folder.getFile();
                if (candidate == null || !ProjectRootAccess.contains(candidate, file)) continue;
                if (nearest == null || candidate.getPath().length() > nearest.root.getPath().length())
                    nearest = new SourceMatch(folder, candidate);
            }
            return nearest;
        }

        private VirtualFile libraryRoot(VirtualFile file, OrderRootType type) {
            if (file == null || !file.isValid() || !ProjectRootAccess.owns(project)) return null;
            VirtualFile deepest = null;
            var table = LibraryTablesRegistrar.getInstance().getLibraryTable(project);
            for (var library : table.getLibraries()) {
                for (var root : library.getFiles(type)) deepest = deeperRoot(deepest, root, file);
            }
            for (var module : ModuleManager.getInstance(project).getModules()) {
                for (var entry : ModuleRootManager.getInstance(module).getOrderEntries()) {
                    if (entry instanceof LibraryOrSdkOrderEntry)
                        for (var root : entry.getFiles(type)) deepest = deeperRoot(deepest, root, file);
                }
            }
            var sdk = ProjectRootManager.getInstance(project).getProjectSdk();
            if (sdk != null) {
                for (var root : sdk.getRootProvider().getFiles(type)) deepest = deeperRoot(deepest, root, file);
            }
            return deepest;
        }

        private static VirtualFile deeperRoot(VirtualFile previous, VirtualFile candidate, VirtualFile file) {
            if (candidate == null || previous != null && previous.getPath().length() >= candidate.getPath().length()) return previous;
            return ProjectRootAccess.contains(candidate, file) ? candidate : previous;
        }
    }
}
