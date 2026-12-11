package com.intellij.openapi.vfs;

import java.io.IOException;

public final class VfsUtilCore {
    private VfsUtilCore() {}

    public static String convertFromUrl(java.net.URL url) {
        String external = url.toExternalForm();
        try {
            if ("jar".equals(url.getProtocol())) {
                int separator = external.indexOf("!/");
                if (separator > 4) {
                    var archive = java.net.URI.create(external.substring(4, separator));
                    if ("file".equals(archive.getScheme()) && archive.getRawAuthority() == null)
                        return "jar://" + archive.getRawPath() + external.substring(separator);
                }
            } else if ("file".equals(url.getProtocol()) && url.getHost().isEmpty()) {
                return "file://" + url.toURI().getRawPath();
            }
        } catch (IllegalArgumentException | java.net.URISyntaxException invalid) {
            return external;
        }
        return external;
    }

    public static String loadText(VirtualFile file) throws IOException {
        return new String(file.contentsToByteArray(), file.getCharset());
    }

    public static VirtualFile findContainingDirectory(VirtualFile file, CharSequence name) {
        for (var directory = file.getParent(); directory != null; directory = directory.getParent()) {
            if (name.toString().contentEquals(directory.getNameSequence())) return directory;
        }
        return null;
    }
}
