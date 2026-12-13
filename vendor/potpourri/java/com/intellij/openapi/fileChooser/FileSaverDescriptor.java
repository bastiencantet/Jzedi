package com.intellij.openapi.fileChooser;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class FileSaverDescriptor extends FileChooserDescriptor {
    private final String description;
    private final List<String> extensions;

    public FileSaverDescriptor(String title, String description, String... extensions) {
        super(true, true, false, false);
        setTitle(Objects.requireNonNull(title));
        this.description = Objects.requireNonNull(description);
        this.extensions = Arrays.stream(extensions).map(extension -> {
            if (extension.isBlank() || extension.startsWith(".") || !FileSaverDialog.isLeafName(extension))
                throw new IllegalArgumentException("Invalid save extension");
            return extension.toLowerCase(Locale.ROOT);
        }).toList();
    }

    public String getDescription() { return description; }

    public List<String> getExtensions() { return extensions; }

    boolean acceptsName(String name) {
        if (!FileSaverDialog.isLeafName(name)) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return extensions.isEmpty() || extensions.stream().anyMatch(extension -> lower.endsWith("." + extension));
    }

    @Override public boolean isFileSelectable(VirtualFile file) {
        return super.isFileSelectable(file) && (file.isDirectory() || acceptsName(file.getName()));
    }
}
