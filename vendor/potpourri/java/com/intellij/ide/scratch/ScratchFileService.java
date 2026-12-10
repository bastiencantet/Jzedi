package com.intellij.ide.scratch;

import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.testFramework.LightVirtualFile;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class ScratchFileService {
    public enum Option { existing_only, create_if_missing, create_new_always }

    public static final class ScratchFile extends LightVirtualFile {
        private final String path;
        private ScratchFile(String path) {
            super(path.substring(path.lastIndexOf('/') + 1));
            this.path = path;
        }
        @Override public String getPath() { return path; }
    }

    private static final ScratchFileService INSTANCE = new ScratchFileService();
    private static final Key<Map<ScratchPath, ScratchFile>> FILES = Key.create("bridge.project.scratchFiles");
    private record ScratchPath(RootType root, String relative) {}

    private ScratchFileService() {}
    public static ScratchFileService getInstance() { return INSTANCE; }

    public com.intellij.openapi.vfs.VirtualFile findFile(RootType root, String relative, Option option) throws IOException {
        Project project = CommandProcessor.getInstance().getCurrentCommandProject();
        if (project == null || project.isDisposed()) throw new IOException("Scratch files require an active project command");
        if (relative.length() > 1024 || relative.indexOf('\0') >= 0 || relative.indexOf('\\') >= 0)
            throw new IOException("Invalid scratch file path");
        for (String part : relative.split("/", -1))
            if (part.isBlank() || part.equals(".") || part.equals("..")) throw new IOException("Invalid scratch file path");

        var key = new ScratchPath(root, relative);
        var files = project.getUserData(FILES);
        if (files == null) files = project.putUserDataIfAbsent(FILES, new HashMap<>());
        var existing = files.get(key);
        if (option == Option.existing_only || existing != null && option == Option.create_if_missing) return existing;
        if (files.size() >= 64 && existing == null) throw new IOException("Too many scratch files in this project");
        if (existing != null) {
            int suffix = 2;
            do {
                key = new ScratchPath(root, relative + "." + suffix++);
            } while (files.containsKey(key));
            if (files.size() >= 64) throw new IOException("Too many scratch files in this project");
        }
        var file = new ScratchFile("/scratch/" + root.getId() + "/" + key.relative());
        files.put(key, file);
        return file;
    }
}
