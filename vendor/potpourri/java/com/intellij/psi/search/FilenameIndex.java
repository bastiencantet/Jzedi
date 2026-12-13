package com.intellij.psi.search;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import com.intellij.util.Processor;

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

    /** Visit local files in the scope without following symlinks. */
    public static boolean processFiles(GlobalSearchScope scope, Predicate<Path> select,
                                       Processor<? super VirtualFile> processor) {
        if (scope == GlobalSearchScope.EMPTY_SCOPE) return true;
        var project = scope.getProject();
        String base = project == null ? null : project.getBasePath();
        if (base == null) throw IndexNotReadyException.create("File lookup requires a local project directory");
        Path root = Path.of(base).toAbsolutePath().normalize();
        try (var paths = Files.walk(root)) {
            var entries = paths.iterator();
            int visited = 0;
            while (entries.hasNext()) {
                Path path = entries.next();
                if (++visited > 20_000) throw IndexNotReadyException.create("Project file lookup exceeds the scan limit");
                ProgressManager.checkCanceled();
                if (!select.test(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                var file = VirtualFileManager.getInstance().findFileByNioPath(path);
                if (file != null && scope.contains(file) && !processor.process(file)) return false;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not search the local project", failure);
        }
        return true;
    }
}
