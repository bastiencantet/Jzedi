package com.intellij.openapi.util;

import com.intellij.ui.JBColor;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.DocumentLimits;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.parser.resources.ResourcePolicy;
import java.awt.AlphaComposite;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.xml.stream.XMLInputFactory;
import java.io.*;
import java.net.*;
import java.util.Objects;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.swing.Icon;

/** Resolve bounded local icon resources from the plugin class path without desktop or network access. */
public final class IconLoader {
    private IconLoader() {}
    private static final int LIMIT = 1024 * 1024;
    private static final int MAX_SCALED_DIMENSION = 4096;

    // One retained variant per decoded resource; no static cache retains a plugin or its loader.
    private static final class ResourceIcon implements ScalableIcon {
        private final BufferedImage image;
        private final ResourceIcon original;
        private final float scale;
        private final int width;
        private final int height;
        private ResourceIcon variant;

        ResourceIcon(BufferedImage image) {
            this.image = image;
            original = this;
            scale = 1;
            width = image.getWidth();
            height = image.getHeight();
        }

        private ResourceIcon(ResourceIcon original, float scale, int width, int height) {
            this.image = original.image;
            this.original = original;
            this.scale = scale;
            this.width = width;
            this.height = height;
        }

        @Override public float getScale() { return scale; }
        @Override public int getIconWidth() { return width; }
        @Override public int getIconHeight() { return height; }

        @Override public Icon scale(float factor) {
            // CachedImageIcon treats 1 as a no-op; other factors replace object scale.
            if (factor == 1 || factor == scale) return this;
            return original.variant(factor);
        }

        private synchronized ResourceIcon variant(float factor) {
            if (variant != null && variant.scale == factor) return variant;
            if (!Float.isFinite(factor) || factor <= 0 ||
                    factor * width > MAX_SCALED_DIMENSION || factor * height > MAX_SCALED_DIMENSION)
                throw new IllegalArgumentException("Invalid icon scale: " + factor);
            variant = new ResourceIcon(this, factor,
                    Math.max(1, Math.round(width * factor)), Math.max(1, Math.round(height * factor)));
            return variant;
        }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                if (painter instanceof Graphics2D g2)
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                painter.drawImage(image, x, y, width, height, component);
            } finally {
                painter.dispose();
            }
        }
    }

    public static Icon getTransparentIcon(Icon icon) {
        return getTransparentIcon(icon, 0.5f);
    }

    public static Icon getTransparentIcon(Icon icon, float alpha) {
        return new TransparentIcon(Objects.requireNonNull(icon), alpha);
    }

    private record TransparentIcon(Icon icon, float alpha) implements Icon {
        @Override public int getIconWidth() { return icon.getIconWidth(); }
        @Override public int getIconHeight() { return icon.getIconHeight(); }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = (Graphics2D) graphics.create();
            try {
                painter.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
                icon.paintIcon(component, painter, x, y);
            } finally {
                painter.dispose();
            }
        }
    }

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
        if (loader == null || !(path.endsWith(".png") || path.endsWith(".svg")) || path.length() > 1024) return null;
        String name = path.startsWith("/") ? path.substring(1) : path;
        for (String part : name.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..") || !part.matches("[a-zA-Z0-9_@. +()-]+"))
                return null;
        String suffix = name.substring(name.length() - 4);
        boolean svg = suffix.equals(".svg");
        if (!JBColor.isBright() && !name.endsWith("_dark" + suffix)) {
            Icon alternate = read(loader.getResource(name.substring(0, name.length() - 4) + "_dark" + suffix), svg);
            if (alternate != null) return alternate;
        }
        return read(loader.getResource(name), svg);
    }

    public static Icon findIcon(URL url) { return findIcon(url, true); }

    public static Icon findIcon(URL url, boolean useCache) {
        if (url == null || url.getPath().length() > 4096) return null;
        if (url.getPath().endsWith(".svg")) return read(url, true);
        if (url.getPath().endsWith(".png")) return read(url, false);
        return null;
    }

    private static Icon read(URL resource, boolean svg) {
        if (resource == null || !java.util.Set.of("file", "jar").contains(resource.getProtocol())) return null;
        try {
            var connection = resource.openConnection();
            connection.setUseCaches(false);
            URL source = connection instanceof JarURLConnection jar ? jar.getJarFileURL() : resource;
            if (!source.getProtocol().equals("file") || !source.getHost().isEmpty()) return null;
            byte[] data;
            try (var stream = connection.getInputStream()) { data = stream.readNBytes(LIMIT + 1); }
            if (data.length > LIMIT) return null;
            if (svg) {
                try { return Svg.read(data); }
                catch (NoClassDefFoundError unavailable) { return null; }
            }
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
                var readers = ImageIO.getImageReadersByFormatName("png");
                if (!readers.hasNext()) return null;
                var reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width <= 0 || height <= 0 || width > 512 || height > 512) return null;
                    var image = reader.read(0);
                    return image == null ? null : new ResourceIcon(image);
                } finally { reader.dispose(); }
            }
        } catch (IOException | IllegalArgumentException error) { return null; }
    }

    private static final class Svg {
        static Icon read(byte[] data) {
            var xml = XMLInputFactory.newDefaultFactory();
            xml.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            xml.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            xml.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
            xml.setXMLResolver((publicId, systemId, base, namespace) -> {
                throw new javax.xml.stream.XMLStreamException("External entities are disabled in icon files");
            });
            var options = LoaderContext.builder().externalResourcePolicy(ResourcePolicy.DENY_ALL)
                    .documentLimits(new DocumentLimits(30, 8, 1024)).build();
            var document = new SVGLoader().load(
                    () -> xml.createXMLEventReader(new ByteArrayInputStream(data)), URI.create("about:blank"), options);
            if (document == null) return null;
            var size = document.size();
            int width = (int)Math.ceil(size.getWidth());
            int height = (int)Math.ceil(size.getHeight());
            if (width <= 0 || height <= 0 || width > 512 || height > 512) return null;
            var icon = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            var graphics = icon.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                document.render(null, graphics);
            } finally {
                graphics.dispose();
            }
            return new ResourceIcon(icon);
        }
    }
}
