package com.intellij.openapi.vcs;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.history.VcsRevisionNumber;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public abstract class AbstractVcs extends StartedActivated {
    protected static final String ourIntegerPattern = "\\d+";
    protected final Project myProject;
    private final VcsKey key;

    public AbstractVcs(Project project, String name) {
        myProject = Objects.requireNonNull(project);
        key = createKey(name);
    }

    @Override protected void start() throws VcsException {}
    @Override protected void shutdown() {}
    @Override protected void activate() {}
    @Override protected void deactivate() {}

    public final String getName() { return key.getName(); }
    public abstract String getDisplayName();
    public String getShortName() { return getDisplayName(); }
    public String getShortNameWithMnemonic() { return "VC_S"; }

    public Project getProject() { return myProject; }
    protected static VcsKey createKey(String name) { return new VcsKey(name); }
    public final VcsKey getKeyInstanceMethod() { return key; }
    public VcsType getType() { return VcsType.centralized; }

    public boolean isWithCustomMenu() { return false; }
    public boolean isWithCustomShelves() { return false; }
    public boolean isCommitActionDisabled() { return false; }
    public boolean isUpdateActionDisabled() { return false; }
    public boolean isTrackingUnchangedContent() { return false; }
    public boolean areDirectoriesVersionedItems() { return false; }
    public boolean arePartialChangelistsSupported() { return false; }
    public boolean isVcsBackgroundOperationsAllowed(VirtualFile root) { return true; }
    public boolean allowsRemoteCalls(VirtualFile file) { return true; }
    public boolean fileListenerIsSynchronous() { return true; }
    public boolean needsCaseSensitiveDirtyScope() { return false; }

    public VcsRevisionNumber parseRevisionNumber(String revision, FilePath path) throws VcsException {
        return parseRevisionNumber(revision);
    }

    public VcsRevisionNumber parseRevisionNumber(String revision) throws VcsException { return null; }
    public String getRevisionPattern() { return null; }

    public void enableIntegration() { enableIntegration(null); }

    public void enableIntegration(VirtualFile targetDirectory) {
        ProjectLevelVcsManager.getInstance(myProject).enableIntegration(this, targetDirectory);
    }

    public boolean allowsNestedRoots() { return false; }

    @Deprecated
    public <S> List<S> filterUniqueRoots(List<S> roots, Function<? super S, ? extends VirtualFile> converter) {
        if (allowsNestedRoots() || roots.size() < 2) return roots;

        Function<S, Path> pathOf = root -> ProjectLevelVcsManager.localPath(converter.apply(root).getPath());
        roots.sort(Comparator.comparing(pathOf));
        var retained = new HashSet<Path>();
        for (var iterator = roots.iterator(); iterator.hasNext();) {
            Path path = pathOf.apply(iterator.next());
            Path ancestor = path;
            while (ancestor != null && !retained.contains(ancestor)) {
                ancestor = ancestor.getParent();
            }
            if (ancestor == null) {
                retained.add(path);
            } else {
                iterator.remove();
            }
        }
        return roots;
    }

    @Override public boolean equals(Object other) {
        return other instanceof AbstractVcs vcs && getClass() == vcs.getClass() && key.equals(vcs.key);
    }

    @Override public int hashCode() { return key.hashCode(); }
    @Override public String toString() { return getName(); }
}
