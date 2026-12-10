package com.intellij.openapi.vcs;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Project-scoped VCS mappings backed only by declared path metadata. */
public class ProjectLevelVcsManager {
    public static final Companion Companion = new Companion();

    public static final class Companion {
        private Companion() {}

        public ProjectLevelVcsManager getInstance(Project project) {
            return ProjectLevelVcsManager.getInstance(project);
        }
    }

    private final Project project;
    private final Map<String, AbstractVcs> supported = new LinkedHashMap<>();
    private List<VcsDirectoryMapping> mappings = List.of();
    private int backgroundOperations;

    protected ProjectLevelVcsManager(Project project) {
        this.project = project;
    }

    public static ProjectLevelVcsManager getInstance(Project project) {
        return project.getService(ProjectLevelVcsManager.class);
    }

    synchronized void enableIntegration(AbstractVcs vcs, VirtualFile targetDirectory) {
        var mapping = targetDirectory == null
            ? VcsDirectoryMapping.createDefault(vcs.getName())
            : new VcsDirectoryMapping(targetDirectory.getPath(), vcs.getName());
        setDirectoryMappings(List.of(mapping));
        supported.put(vcs.getName(), vcs);
    }

    public synchronized AbstractVcs findVcsByName(String name) { return supported.get(name); }

    public synchronized AbstractVcs[] getAllSupportedVcss() {
        return supported.values().toArray(AbstractVcs[]::new);
    }

    public synchronized AbstractVcs[] getAllActiveVcss() {
        return mappings.stream()
            .map(mapping -> supported.get(mapping.getVcs()))
            .filter(Objects::nonNull)
            .distinct()
            .toArray(AbstractVcs[]::new);
    }

    public boolean hasActiveVcss() { return getAllActiveVcss().length != 0; }

    public AbstractVcs getSingleVCS() {
        var active = getAllActiveVcss();
        return active.length == 1 ? active[0] : null;
    }

    public boolean checkVcsIsActive(AbstractVcs vcs) { return checkVcsIsActive(vcs.getName()); }

    public synchronized boolean checkVcsIsActive(String name) {
        return supported.containsKey(name) && mappings.stream().anyMatch(mapping -> mapping.getVcs().equals(name));
    }

    public synchronized List<VcsDirectoryMapping> getDirectoryMappings() { return mappings; }

    public synchronized List<VcsDirectoryMapping> getDirectoryMappings(AbstractVcs vcs) {
        return mappings.stream().filter(mapping -> mapping.getVcs().equals(vcs.getName())).toList();
    }

    public synchronized void setDirectoryMappings(List<VcsDirectoryMapping> mappings) {
        var unique = new LinkedHashMap<Path, VcsDirectoryMapping>();
        for (var mapping : mappings) {
            unique.put(mappingKey(mapping), mapping);
        }
        this.mappings = List.copyOf(unique.values());
    }

    public synchronized void setDirectoryMapping(String path, String vcsName) {
        var replacement = new VcsDirectoryMapping(path, vcsName);
        var updated = new ArrayList<>(mappings);
        updated.add(replacement);
        setDirectoryMappings(updated);
    }

    public synchronized boolean hasAnyMappings() {
        return mappings.stream().anyMatch(mapping -> !mapping.isNoneMapping());
    }

    public VcsDirectoryMapping getDirectoryMappingFor(FilePath file) {
        var root = file == null || file.isNonLocal() ? null : findMapping(file.getPath());
        return root == null ? null : root.mapping();
    }

    public VcsRoot getVcsRootObjectFor(FilePath file) {
        return file == null || file.isNonLocal() ? null : findRoot(file.getPath());
    }

    public VcsRoot getVcsRootObjectFor(VirtualFile file) {
        return file == null || !file.isInLocalFileSystem() ? null : findRoot(file.getPath());
    }

    public AbstractVcs getVcsFor(VirtualFile file) { return vcsOf(getVcsRootObjectFor(file)); }
    public AbstractVcs getVcsFor(FilePath file) { return vcsOf(getVcsRootObjectFor(file)); }
    public VirtualFile getVcsRootFor(VirtualFile file) { return pathOf(getVcsRootObjectFor(file)); }
    public VirtualFile getVcsRootFor(FilePath file) { return pathOf(getVcsRootObjectFor(file)); }

    private static AbstractVcs vcsOf(VcsRoot root) { return root == null ? null : root.getVcs(); }
    private static VirtualFile pathOf(VcsRoot root) { return root == null ? null : root.getPath(); }

    public synchronized VcsRoot[] getAllVcsRoots() {
        var roots = new LinkedHashMap<Path, VcsRoot>();
        for (var mapping : mappings) {
            Path directory = rootPath(mapping);
            if (directory == null || roots.containsKey(directory)) continue;
            VcsRoot root = findRoot(directory.toString());
            if (root != null) roots.put(directory, root);
        }
        return roots.values().toArray(VcsRoot[]::new);
    }

    public VirtualFile[] getAllVersionedRoots() {
        return Arrays.stream(getAllVcsRoots()).map(VcsRoot::getPath).toArray(VirtualFile[]::new);
    }

    public List<VirtualFile> getRootsUnderVcsWithoutFiltering(AbstractVcs vcs) {
        return Arrays.stream(getAllVcsRoots())
            .filter(root -> vcs.equals(root.getVcs()))
            .map(VcsRoot::getPath)
            .toList();
    }

    @SuppressWarnings("deprecation")
    public VirtualFile[] getRootsUnderVcs(AbstractVcs vcs) {
        var roots = new ArrayList<>(getRootsUnderVcsWithoutFiltering(vcs));
        return vcs.filterUniqueRoots(roots, Function.identity()).toArray(VirtualFile[]::new);
    }

    public synchronized void startBackgroundVcsOperation() { backgroundOperations++; }

    public synchronized void stopBackgroundVcsOperation() {
        if (backgroundOperations > 0) backgroundOperations--;
    }

    public synchronized boolean isBackgroundVcsOperationRunning() { return backgroundOperations > 0; }

    private synchronized VcsRoot findRoot(String filePath) {
        var root = findMapping(filePath);
        if (root == null || root.mapping().isNoneMapping()) return null;

        var vcs = supported.get(root.mapping().getVcs());
        return vcs == null ? null : new VcsRoot(vcs, new MappedDirectory(root.directory()));
    }

    private synchronized ResolvedMapping findMapping(String filePath) {
        Path path = localPath(filePath);
        ResolvedMapping best = null;
        for (var mapping : mappings) {
            Path directory = rootPath(mapping);
            if (directory == null || !path.startsWith(directory)) continue;
            if (best == null || directory.getNameCount() > best.directory().getNameCount()
                || (directory.equals(best.directory()) && !mapping.isDefaultMapping())) {
                best = new ResolvedMapping(directory, mapping);
            }
        }
        return best;
    }

    private static Path mappingKey(VcsDirectoryMapping mapping) {
        return mapping.isDefaultMapping() ? null : localPath(mapping.getDirectory());
    }

    private Path rootPath(VcsDirectoryMapping mapping) {
        String directory = mapping.isDefaultMapping() ? project.getBasePath() : mapping.getDirectory();
        return directory == null || directory.isEmpty() ? null : localPath(directory);
    }

    static Path localPath(String path) {
        return Path.of(path.replace('\\', '/')).normalize();
    }

    private record ResolvedMapping(Path directory, VcsDirectoryMapping mapping) {}

    private static final class MappedDirectory extends VirtualFile {
        private final Path directory;

        private MappedDirectory(Path directory) { this.directory = directory; }

        @Override public String getPath() { return directory.toString(); }
        @Override public String getName() {
            return directory.getFileName() == null ? getPath() : super.getName();
        }
        @Override public boolean isDirectory() { return true; }
        @Override public boolean equals(Object other) {
            return other instanceof MappedDirectory root && directory.equals(root.directory);
        }
        @Override public int hashCode() { return directory.hashCode(); }
    }
}
