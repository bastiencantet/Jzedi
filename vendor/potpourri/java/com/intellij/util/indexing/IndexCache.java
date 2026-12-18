package com.intellij.util.indexing;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded memoization of indexer results, never a second copy of project files on disk. */
public final class IndexCache {
    private record Key(ID<?,?> id, String url) {}
    private record Entry(Object index, int version, long generation, FileType type, String text, Map<?,?> data) {}
    private final LinkedHashMap<Key,Entry> entries = new LinkedHashMap<>(64, 0.75f, true);
    private final ThreadLocal<java.util.Set<Key>> active = ThreadLocal.withInitial(java.util.HashSet::new);
    private int characters;

    @SuppressWarnings("unchecked")
    <K,V> Map<K,V> read(Project project, VirtualFile file, FileBasedIndexExtension<K,V> index, long generation) {
        var key = new Key(index.getName(), file.getUrl());
        var running = active.get();
        if (!running.add(key)) throw IndexNotReadyException.create("Recursive index query " + key.id());
        try {
            var psi = file.isDirectory() ? null : PsiManager.getInstance(project).findFile(file);
            if (psi == null && !file.isDirectory() && index.dependsOnFileContent()) return Map.of();
            var text = psi == null ? "" : psi.getText();
            var type = file.getFileType();
            int version = index.getVersion();
            synchronized (entries) {
                var old = entries.get(key);
                if (old != null && old.index == index && old.generation == generation && old.version == version
                        && old.type == type && old.text.equals(text)) return (Map<K,V>) old.data;
            }
            var input = new Content(project, file, psi, text);
            var result = Collections.unmodifiableMap(new LinkedHashMap<>(index.getIndexer().map(input)));
            if (result.size() <= 4096 && text.length() <= 262144) synchronized (entries) {
                var old = entries.put(key, new Entry(index, version, generation, type, text, result));
                characters += text.length() - (old == null ? 0 : old.text.length());
                while (entries.size() > 128 || characters > 1048576) {
                    var first = entries.keySet().iterator().next();
                    characters -= entries.remove(first).text.length();
                }
            }
            return result;
        } finally {
            running.remove(key);
            if (running.isEmpty()) active.remove();
        }
    }

    private static final class Content extends UserDataHolderBase implements FileContent {
        private final Project project;
        private final VirtualFile file;
        private final PsiFile psi;
        private final String text;
        Content(Project project, VirtualFile file, PsiFile psi, String text) {
            this.project = project;
            this.file = file;
            this.psi = psi;
            this.text = text;
        }
        @Override public Project getProject() { return project; }
        @Override public VirtualFile getFile() { return file; }
        @Override public String getFileName() { return file.getName(); }
        @Override public FileType getFileType() { return file.getFileType(); }
        @Override public byte[] getContent() { return text.getBytes(StandardCharsets.UTF_8); }
        @Override public CharSequence getContentAsText() { return text; }
        @Override public PsiFile getPsiFile() {
            if (psi == null) throw IndexNotReadyException.create("No text PSI for this input");
            return psi;
        }
    }
}
