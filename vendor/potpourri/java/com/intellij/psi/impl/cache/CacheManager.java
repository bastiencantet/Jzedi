package com.intellij.psi.impl.cache;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.Processor;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.regex.Pattern;

/** Finds candidate project files for PSI consumers. */
public interface CacheManager {
    static CacheManager getInstance(Project project) {
        return project.getService(ScopedTextSearch.class);
    }

    boolean processVirtualFilesWithAllWords(Collection<String> words, short context, GlobalSearchScope scope,
                                           boolean caseSensitive, Processor<? super VirtualFile> processor);

    final class ScopedTextSearch implements CacheManager {
        private final Project project;
        private ScopedTextSearch(Project project) { this.project = project; }

        @Override public boolean processVirtualFilesWithAllWords(Collection<String> words, short context,
                GlobalSearchScope scope, boolean caseSensitive, Processor<? super VirtualFile> processor) {
            if (scope.getProject() != project) throw new IllegalArgumentException("The search scope belongs to another project");
            int options = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
            var queries = words.stream().map(word -> Pattern.compile(Pattern.quote(word), options)).toList();
            return FilenameIndex.processFiles(scope, ignored -> true, file -> {
                if (file.getFileType().isBinary()) return true;
                try (var input = file.getInputStream()) {
                    byte[] data = input.readNBytes(1024 * 1024 + 1);
                    if (data.length > 1024 * 1024)
                        throw new IllegalStateException("File exceeds the candidate text search limit");
                    String text = new String(data, StandardCharsets.UTF_8);
                    return queries.stream().anyMatch(query -> !query.matcher(text).find()) || processor.process(file);
                } catch (IOException failure) {
                    throw new UncheckedIOException("Could not read a project search candidate", failure);
                }
            });
        }
    }
}
