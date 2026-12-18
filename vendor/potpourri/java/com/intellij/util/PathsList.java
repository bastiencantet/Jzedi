package com.intellij.util;

import com.intellij.openapi.vfs.VirtualFile;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public class PathsList {
    private final LinkedHashSet<String> paths = new LinkedHashSet<>();
    private final LinkedHashSet<String> tail = new LinkedHashSet<>();

    public void add(String path) { addParts(paths, path); }
    public void add(VirtualFile file) { if (file != null) add(file.getPath()); }
    public void addTail(String path) { addParts(tail, path); }
    public void addFirst(String path) {
        var ordered = new LinkedHashSet<String>();
        addParts(ordered, path);
        ordered.addAll(paths);
        paths.clear();
        paths.addAll(ordered);
    }
    public void remove(String path) { paths.remove(path); tail.remove(path); }
    public void clear() { paths.clear(); tail.clear(); }
    public boolean isEmpty() { return paths.isEmpty() && tail.isEmpty(); }
    public List<String> getPathList() {
        var ordered = new LinkedHashSet<>(paths);
        ordered.addAll(tail);
        return new ArrayList<>(ordered);
    }
    public String getPathsString() { return String.join(File.pathSeparator, getPathList()); }

    private static void addParts(LinkedHashSet<String> target, String path) {
        if (path == null || path.isEmpty()) return;
        for (String part : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) if (!part.isBlank()) target.add(part);
    }
}
