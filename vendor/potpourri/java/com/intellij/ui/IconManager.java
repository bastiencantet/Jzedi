package com.intellij.ui;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import java.awt.image.BufferedImage;

public interface IconManager {
    static IconManager getInstance() { return (path, loader, key, flags) -> {
        var url = loader.getResource(path.startsWith("/") ? path.substring(1) : path);
        if (url != null && path.endsWith(".png") && url.getProtocol().equals("jar")) return new ImageIcon(url);
        // GPUI currently uses text-only service rows.
        return new ImageIcon(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), path);
    }; }
    Icon loadRasterizedIcon(String path, ClassLoader loader, int key, int flags);
    default Icon loadRasterizedIcon(String path, String alternate, ClassLoader loader, int key, int flags) {
        return loadRasterizedIcon(path, loader, key, flags);
    }
}
