package com.intellij.psi.search;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.util.Processor;
import com.intellij.util.indexing.IdFilter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import potpourri.ActionFileAccess;
import potpourri.WindowPool;

/** A bounded exact-name lookup within an approved local project directory. */
public final class FilenameIndex {
    private FilenameIndex() {}

    public static Collection<VirtualFile> getVirtualFilesByName(String name, GlobalSearchScope scope) {
        var matches = new ArrayList<VirtualFile>();
        processFiles(scope, path -> path.getFileName() != null && path.getFileName().toString().equals(name),
                     file -> {
                         matches.add(file);
                         return true;
                     });
        return List.copyOf(matches);
    }

    public static boolean processFilesByNames(Set<String> names, boolean caseSensitive, GlobalSearchScope scope,
                                              IdFilter idFilter, Processor<? super VirtualFile> processor) {
        Objects.requireNonNull(names);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(processor);
        if (names.isEmpty() || scope == GlobalSearchScope.EMPTY_SCOPE) return true;
        if (idFilter != null) throw IndexNotReadyException.create("Local project lookup has no indexed file IDs");
        var selected = Set.copyOf(names);
        return processLocalEntries(scope, true, path -> {
            Path name = path.getFileName();
            if (name == null) return false;
            String value = name.toString();
            return caseSensitive ? selected.contains(value) : selected.stream().anyMatch(value::equalsIgnoreCase);
        }, processor);
    }

    /** Visit local files in the scope without following symlinks. */
    public static boolean processFiles(GlobalSearchScope scope, Predicate<Path> select,
                                       Processor<? super VirtualFile> processor) {
        return walk(scope, false, false, select, processor);
    }

    public static boolean processLocalEntries(GlobalSearchScope scope, boolean directories, Predicate<Path> select,
                                       Processor<? super VirtualFile> processor) {
        return walk(scope, directories, true, select, processor);
    }

    private static boolean walk(GlobalSearchScope scope, boolean directories, boolean requireApprovedRoot,
                                Predicate<Path> select, Processor<? super VirtualFile> processor) {
        if (scope == GlobalSearchScope.EMPTY_SCOPE) return true;
        var project = scope.getProject();
        String base = project == null ? null : project.getBasePath();
        if (base == null) throw IndexNotReadyException.create("File lookup requires a local project directory");
        Path root = Path.of(base).toAbsolutePath().normalize();
        if (requireApprovedRoot) {
            var owner = WindowPool.windowOwnerOf(WindowPool.pluginCallerLoader());
            if (project.isDisposed() || (owner != null && WindowPool.windowProjectOf(owner) != project))
                throw IndexNotReadyException.create("The search scope has no live project owner");
            if (!Path.of(base).isAbsolute())
                throw IndexNotReadyException.create("File lookup requires an absolute project directory");
            if (scope.isSearchInLibraries() && com.intellij.openapi.roots.libraries.LibraryTablesRegistrar
                    .getInstance().getLibraryTable(project).getLibraries().length != 0)
                throw IndexNotReadyException.create("Local project lookup cannot enumerate library indexes");
            try {
                ActionFileAccess.checkLookup(root);
                if (!root.equals(root.toRealPath()) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
                    throw IndexNotReadyException.create("File lookup requires a canonical project directory");
            } catch (IOException failure) {
                throw IndexNotReadyException.create("The project directory cannot be searched");
            }
        }
        try (var paths = Files.walk(root)) {
            var entries = paths.iterator();
            int visited = 0;
            while (entries.hasNext()) {
                Path path = entries.next();
                if (++visited > 20_000) throw IndexNotReadyException.create("Project file lookup exceeds the scan limit");
                ProgressManager.checkCanceled();
                if (requireApprovedRoot && project.isDisposed())
                    throw IndexNotReadyException.create("The project closed during file lookup");
                if (!select.test(path) || (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && !(directories && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)))) continue;
                if (requireApprovedRoot && !path.equals(path.toRealPath())) continue;
                var file = VirtualFileManager.getInstance().findFileByNioPath(path);
                if (file != null && scope.contains(file) && !processor.process(file)) return false;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not search the local project", failure);
        }
        return true;
    }
}
