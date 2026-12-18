package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public interface ContentEntry extends Synthetic {
    VirtualFile getFile();
    String getUrl();
    SourceFolder[] getSourceFolders();
    ExcludeFolder[] getExcludeFolders();
    default VirtualFile[] getSourceFolderFiles() {
        return Arrays.stream(getSourceFolders()).map(SourceFolder::getFile).filter(Objects::nonNull).toArray(VirtualFile[]::new);
    }
    default List<String> getExcludeFolderUrls() {
        return Arrays.stream(getExcludeFolders()).map(ExcludeFolder::getUrl).toList();
    }
    default VirtualFile[] getExcludeFolderFiles() {
        return Arrays.stream(getExcludeFolders()).map(ExcludeFolder::getFile).filter(Objects::nonNull).toArray(VirtualFile[]::new);
    }
    SourceFolder addSourceFolder(VirtualFile file, boolean tests);
    SourceFolder addSourceFolder(VirtualFile file, boolean tests, String packagePrefix);
    SourceFolder addSourceFolder(String url, boolean tests);
    void removeSourceFolder(SourceFolder folder);
    void clearSourceFolders();
    ExcludeFolder addExcludeFolder(VirtualFile file);
    ExcludeFolder addExcludeFolder(String url);
    default ExcludeFolder addExcludeFolder(String url, boolean synthetic) { return addExcludeFolder(url); }
    void removeExcludeFolder(ExcludeFolder folder);
    boolean removeExcludeFolder(String url);
    void clearExcludeFolders();
    List<String> getExcludePatterns();
    void addExcludePattern(String pattern);
    void removeExcludePattern(String pattern);
    void setExcludePatterns(List<String> patterns);
    ModuleRootModel getRootModel();
}
