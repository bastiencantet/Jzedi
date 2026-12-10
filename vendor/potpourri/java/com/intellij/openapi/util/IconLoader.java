package com.intellij.openapi.util;

import com.intellij.ui.JBColor;
import java.io.*;
import java.net.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.swing.*;

/** Resolve small PNG resources from the plugin class path without desktop or network access. */
public final class IconLoader {
    private IconLoader() {}
    private static final int LIMIT = 1024 * 1024;

    public static Icon getIcon(String path, Class<?> owner) {
        return required(path, findIcon(path, owner));
    }
    public static Icon getIcon(String path, ClassLoader loader) {
        return required(path, findIcon(path, loader));
    }
    private static Icon required(String path, Icon icon) {
        if (icon == null) throw new IllegalArgumentException("Missing or unsupported icon: " + path);
        return icon;
    }
    public static Icon findIcon(String path, Class<?> owner) {
        String prefix = owner.getPackageName().replace('.', '/');
        return findIcon(path.startsWith("/") || prefix.isEmpty() ? path : prefix + "/" + path, owner.getClassLoader());
    }
    public static Icon findIcon(String path, ClassLoader loader) {
        if (loader == null || !path.endsWith(".png") || path.length() > 1024) return null;
        String name = path.startsWith("/") ? path.substring(1) : path;
        for (String part : name.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..") || !part.matches("[a-zA-Z0-9_@. +()-]+"))
                return null;
        if (!JBColor.isBright() && !name.endsWith("_dark.png")) {
            Icon alternate = read(loader.getResource(name.substring(0, name.length() - 4) + "_dark.png"));
            if (alternate != null) return alternate;
        }
        return read(loader.getResource(name));
    }

    private static Icon read(URL resource) {
        if (resource == null) return null;
        try {
            var connection = resource.openConnection();
            connection.setUseCaches(false);
            URL source = connection instanceof JarURLConnection jar ? jar.getJarFileURL() : resource;
            if (!source.getProtocol().equals("file") || !source.getHost().isEmpty()) return null;
            byte[] data;
            try (var stream = connection.getInputStream()) { data = stream.readNBytes(LIMIT + 1); }
            if (data.length > LIMIT) return null;
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
                var readers = ImageIO.getImageReadersByFormatName("png");
                if (!readers.hasNext()) return null;
                var reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width <= 0 || height <= 0 || width > 512 || height > 512) return null;
                    return new ImageIcon(reader.read(0));
                } finally { reader.dispose(); }
            }
        } catch (IOException | IllegalArgumentException error) { return null; }
    }
}
