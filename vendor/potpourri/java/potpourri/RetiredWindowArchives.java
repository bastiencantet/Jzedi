package potpourri;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.CodeSigner;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/** Backing files for linkage from callbacks that outlive a Services window. */
final class RetiredWindowArchives {
    record ClassBytes(byte[] bytes, Manifest manifest, CodeSigner[] signers) {}

    record Archive(URL original, Path backing, boolean primary) {
        private JarFile open() throws IOException {
            return new JarFile(backing.toFile(), true, JarFile.OPEN_READ, Runtime.version());
        }

        boolean contains(String resource) throws IOException {
            try (var jar = open()) { return jar.getJarEntry(resource) != null; }
        }

        ClassBytes read(String resource) throws IOException {
            try (var jar = open()) {
                var entry = jar.getJarEntry(resource);
                if (entry == null || entry.isDirectory()) return null;
                try (var input = jar.getInputStream(entry)) {
                    var bytes = input.readAllBytes();
                    return new ClassBytes(bytes, jar.getManifest(), entry.getCodeSigners());
                }
            }
        }
    }

    private Path directory;

    Archive snapshot(URL original, Path source, boolean primary) throws IOException {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid window library");
        if (directory == null) {
            directory = Files.createTempDirectory(Path.of(System.getProperty("java.io.tmpdir")),
                                                  "potpourri-window-archives-");
        }
        var digest = digest(source);
        var backing = directory.resolve(digest + ".jar");
        if (Files.notExists(backing, LinkOption.NOFOLLOW_LINKS)) {
            var pending = Files.createTempFile(directory, "archive-", ".pending");
            try {
                try (var input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
                    Files.copy(input, pending, StandardCopyOption.REPLACE_EXISTING);
                }
                if (!digest.equals(digest(pending))) throw new IOException("Window library changed during staging");
                Files.move(pending, backing, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(pending);
            }
        } else if (!Files.isRegularFile(backing, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid backing window archive");
        }
        return new Archive(original, backing, primary);
    }

    private static String digest(Path path) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
