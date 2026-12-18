package com.intellij.util.indexing;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootAccess;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.Consumer;
import com.intellij.util.Processor;
import com.intellij.util.io.KeyDescriptor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** On-demand indexes owned by the worker. Only approved local project files can be indexed. */
public abstract class FileBasedIndex {
    public interface InputFilter { boolean acceptInput(VirtualFile file); }
    public interface FileTypeSpecificInputFilter extends InputFilter {
        void registerFileTypesUsedForIndexing(Consumer<? super FileType> consumer);
    }
    public interface ValueProcessor<V> { boolean process(VirtualFile file, V value); }
    public static final class Local extends FileBasedIndex {}

    private final AtomicLong generation = new AtomicLong();
    private final Map<String,Integer> numbers = new LinkedHashMap<>();

    public static FileBasedIndex getInstance() {
        return ApplicationManager.getApplication().getService(Local.class);
    }
    public static int getFileId(VirtualFile file) {
        var ids = getInstance().numbers;
        synchronized (ids) { return ids.computeIfAbsent(file.getUrl(), ignored -> ids.size() + 1); }
    }
    public VirtualFile findFileById(Project project, int id) {
        check(project);
        String url = null;
        synchronized (numbers) {
            for (var entry : numbers.entrySet()) if (entry.getValue() == id) { url = entry.getKey(); break; }
        }
        if (url == null) return null;
        VirtualFile file = com.intellij.openapi.vfs.VirtualFileManager.getInstance().findFileByUrl(url);
        return file != null && ProjectFileIndex.getInstance(project).isInContent(file) ? file : null;
    }
    public IdFilter projectIndexableFiles(Project project) {
        check(project);
        return new IdFilter() {
            @Override public boolean containsFileId(int id) { return findFileById(project, id) != null; }
        };
    }

    private void check(Project project) {
        if (getInstance() != this || !ProjectRootAccess.owns(project)
                || (potpourri.WindowPool.isHostedProject(project) && potpourri.WindowPool.currentWindowProject() != project))
            throw IndexNotReadyException.create("Index belongs to another or closed project");
    }

    @SuppressWarnings("unchecked")
    private <K,V> FileBasedIndexExtension<K,V> extension(ID<K,V> id) {
        var extensions = FileBasedIndexExtension.EXTENSION_POINT_NAME.getExtensionList();
        if (ID.findByName(id.getName()) != (Object) id) throw IndexNotReadyException.create("Foreign index " + id);
        for (var extension : extensions)
            if (extension.getName() == id) return (FileBasedIndexExtension<K,V>) extension;
        throw IndexNotReadyException.create("No index extension for " + id);
    }

    private interface Visitor<K,V> { boolean visit(VirtualFile file, Map<K,V> data, KeyDescriptor<K> descriptor); }

    private <K,V> boolean scan(ID<K,V> id, VirtualFile single, GlobalSearchScope scope, IdFilter filter,
                               Visitor<K,V> visitor) {
        if (scope == GlobalSearchScope.EMPTY_SCOPE) return true;
        Project project = scope.getProject();
        check(project);
        var index = extension(id);
        var inputs = index.getInputFilter();
        var descriptor = index.getKeyDescriptor();
        var cache = project.getService(IndexCache.class);
        var roots = ProjectFileIndex.getInstance(project);
        long version = generation.get();
        Processor<VirtualFile> visit = file -> {
            com.intellij.openapi.progress.ProgressManager.checkCanceled();
            check(project);
            if (!file.isValid() || !scope.contains(file) || !roots.isInContent(file)
                    || (file.isDirectory() && !index.indexDirectories())
                    || (filter != null && !filter.containsFileId(getFileId(file))) || !inputs.acceptInput(file))
                return true;
            var data = cache.read(project, file, index, version);
            return data.isEmpty() || visitor.visit(file, data, descriptor);
        };
        return single == null ? FilenameIndex.processLocalEntries(scope, index.indexDirectories(), path -> true, visit)
                : visit.process(single);
    }

    public <K,V> Map<K,V> getFileData(ID<K,V> id, VirtualFile file, Project project) {
        var result = new LinkedHashMap<K,V>();
        scan(id, java.util.Objects.requireNonNull(file), GlobalSearchScope.projectScope(project), null,
                (source, data, descriptor) -> { result.putAll(data); return true; });
        return Collections.unmodifiableMap(result);
    }
    public <V> V getSingleEntryIndexData(ID<Integer,V> id, VirtualFile file, Project project) {
        var values = getFileData(id, file, project).values();
        return values.isEmpty() ? null : values.iterator().next();
    }
    public <K,V> boolean processValues(ID<K,V> id, K key, VirtualFile file, ValueProcessor<? super V> processor,
                                        GlobalSearchScope scope) {
        return processValues(id, key, file, processor, scope, null);
    }
    public <K,V> boolean processValues(ID<K,V> id, K key, VirtualFile file, ValueProcessor<? super V> processor,
                                        GlobalSearchScope scope, IdFilter filter) {
        return scan(id, file, scope, filter, (source, data, descriptor) -> {
            for (var entry : data.entrySet())
                if (descriptor.isEqual(key, entry.getKey())) return processor.process(source, entry.getValue());
            return true;
        });
    }
    public <K,V> List<V> getValues(ID<K,V> id, K key, GlobalSearchScope scope) {
        var values = new LinkedHashSet<V>();
        processValues(id, key, null, (file, value) -> { values.add(value); return true; }, scope);
        return new ArrayList<>(values);
    }
    public <K,V> Collection<VirtualFile> getContainingFiles(ID<K,V> id, K key, GlobalSearchScope scope) {
        var result = new ArrayList<VirtualFile>();
        processValues(id, key, null, (file, value) -> result.add(file), scope);
        return result;
    }
    public <K,V> Iterator<VirtualFile> getContainingFilesIterator(ID<K,V> id, K key, GlobalSearchScope scope) {
        return getContainingFiles(id, key, scope).iterator();
    }
    public <K> Collection<K> getAllKeys(ID<K,?> id, Project project) {
        var keys = new ArrayList<K>();
        processAllKeys(id, keys::add, project);
        return keys;
    }
    public <K> boolean processAllKeys(ID<K,?> id, Processor<? super K> out, Project project) {
        return processAllKeys(id, out, GlobalSearchScope.projectScope(project), null);
    }
    public <K> boolean processAllKeys(ID<K,?> id, Processor<? super K> out, GlobalSearchScope scope, IdFilter filter) {
        var buckets = new LinkedHashMap<Integer,List<K>>();
        return scan(id, null, scope, filter, (file, data, descriptor) -> {
            for (var key : data.keySet()) {
                var bucket = buckets.computeIfAbsent(descriptor.getHashCode(key), ignored -> new ArrayList<>());
                if (bucket.stream().anyMatch(old -> descriptor.isEqual(old, key))) continue;
                bucket.add(key);
                if (!out.process(key)) return false;
            }
            return true;
        });
    }

    private <K,V> boolean matching(ID<K,V> id, Collection<? extends K> keys, GlobalSearchScope scope,
                                    IdFilter filter, Condition<? super V> condition,
                                    Processor<? super VirtualFile> out, boolean all) {
        return scan(id, null, scope, filter, (file, data, descriptor) -> {
            for (K key : keys) {
                boolean found = data.entrySet().stream().anyMatch(entry -> descriptor.isEqual(key, entry.getKey())
                        && (condition == null || condition.value(entry.getValue())));
                if (found != all) return all || out.process(file);
            }
            return !all || out.process(file);
        });
    }
    public <K,V> boolean processFilesContainingAllKeys(ID<K,V> id, Collection<? extends K> keys,
            GlobalSearchScope scope, Condition<? super V> condition, Processor<? super VirtualFile> out) {
        return matching(id, keys, scope, null, condition, out, true);
    }
    public <K,V> boolean processFilesContainingAnyKey(ID<K,V> id, Collection<? extends K> keys,
            GlobalSearchScope scope, IdFilter filter, Condition<? super V> condition, Processor<? super VirtualFile> out) {
        return matching(id, keys, scope, filter, condition, out, false);
    }
    public <K,V> boolean getFilesWithKey(ID<K,V> id, Set<? extends K> keys,
            Processor<? super VirtualFile> out, GlobalSearchScope scope) {
        return matching(id, keys, scope, null, null, out, false);
    }
    public void invalidateCaches() { generation.incrementAndGet(); }
    public void requestRebuild(ID<?,?> id) { invalidateCaches(); }
    public void requestRebuild(ID<?,?> id, Throwable reason) { requestRebuild(id); }
    public void requestReindex(VirtualFile file) { invalidateCaches(); }
    public <K,V> void ensureUpToDate(ID<K,V> id, Project project, GlobalSearchScope scope) {
        check(project);
        if (scope != GlobalSearchScope.EMPTY_SCOPE && scope.getProject() != project)
            throw IndexNotReadyException.create("Foreign search scope");
        scan(id, null, scope, null, (file, data, descriptor) -> true);
    }
}
