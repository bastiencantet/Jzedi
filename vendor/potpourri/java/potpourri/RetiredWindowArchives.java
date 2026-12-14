package potpourri;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.ref.Cleaner;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.CodeSigner;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/** Backing files for linkage from callbacks that outlive a Services window. */
final class RetiredWindowArchives {
    record ClassBytes(byte[] bytes, Manifest manifest, CodeSigner[] signers) {}

    private static final Cleaner CLEANER = Cleaner.create();

    private static final class Backing {
        private final String digest;
        private final Path path;
        private Path lastSource;
        private int users;

        private Backing(String digest, Path path) {
            this.digest = digest;
            this.path = path;
        }
    }

    record Archive(URL original, Backing file, boolean primary) {
        Path backing() { return file.path; }

        private JarFile open() throws IOException {
            return new JarFile(backing().toFile(), true, JarFile.OPEN_READ, Runtime.version());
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

    private final Map<String, Backing> byDigest = new HashMap<>();
    // Only the most recent source of each retained backing is indexed.
    private final Map<Path, Backing> bySource = new HashMap<>();
    private Path directory;

    synchronized Archive snapshot(URL original, Path source, boolean primary) throws IOException {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid window library");

        var backing = bySource.get(source);
        // Compare bytes instead of using path, timestamp, size, or file identity alone.
        if (backing == null || !hasSameBytes(source, backing.path)) {
            var digest = digest(source);
            backing = byDigest.get(digest);
            if (backing == null) {
                try {
                    backing = new Backing(digest, copy(source, digest));
                } catch (IOException | RuntimeException failure) {
                    removeEmptyDirectory();
                    throw failure;
                }
                byDigest.put(digest, backing);
            } else if (!Files.isRegularFile(backing.path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Invalid backing window archive");
            }
            rememberSource(backing, source);
        }
        backing.users++;
        return new Archive(original, backing, primary);
    }

    private static boolean hasSameBytes(Path source, Path backing) throws IOException {
        try (var candidate = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS);
             var retained = Files.newInputStream(backing, LinkOption.NOFOLLOW_LINKS)) {
            var candidateBytes = new byte[8192];
            var retainedBytes = new byte[candidateBytes.length];
            int length;
            do {
                length = candidate.readNBytes(candidateBytes, 0, candidateBytes.length);
                if (retained.readNBytes(retainedBytes, 0, retainedBytes.length) != length
                        || Arrays.mismatch(candidateBytes, 0, length, retainedBytes, 0, length) >= 0)
                    return false;
            } while (length == candidateBytes.length);
            return true;
        }
    }

    private void rememberSource(Backing backing, Path source) {
        if (backing.lastSource != null) bySource.remove(backing.lastSource, backing);
        var previous = bySource.put(source, backing);
        if (previous != null && previous != backing) previous.lastSource = null;
        backing.lastSource = source;
    }

    Cleaner.Cleanable attach(Object loader, List<Archive> archives) {
        var owned = List.copyOf(archives);
        // The cleanup action holds archive references only; capturing the loader would prevent cleanup.
        return CLEANER.register(loader, () -> release(owned));
    }

    synchronized void release(List<Archive> archives) {
        for (var archive : archives) {
            var backing = archive.file();
            if (--backing.users != 0) continue;
            byDigest.remove(backing.digest, backing);
            if (backing.lastSource != null) bySource.remove(backing.lastSource, backing);
            try {
                Files.deleteIfExists(backing.path);
            } catch (IOException failure) {
                // The worker's temporary directory remains the final owner if unlinked cleanup fails.
                System.err.println("Could not remove a retired Services archive backing: "
                                   + failure.getClass().getSimpleName());
            }
        }
        removeEmptyDirectory();
    }

    private void removeEmptyDirectory() {
        if (directory == null || !byDigest.isEmpty()) return;
        try {
            // The directory belongs to this store; leave any undeletable entries for worker cleanup.
            Files.deleteIfExists(directory);
            directory = null;
        } catch (IOException failure) {
            System.err.println("Could not remove the retired Services archive directory: "
                               + failure.getClass().getSimpleName());
        }
    }

    private Path copy(Path source, String expected) throws IOException {
        if (directory == null) {
            directory = Files.createTempDirectory(Path.of(System.getProperty("java.io.tmpdir")),
                                                  "potpourri-window-archives-");
        }
        var pending = Files.createTempFile(directory, "archive-", ".pending");
        try {
            var digest = sha256();
            try (var input = new DigestInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), digest)) {
                Files.copy(input, pending, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!expected.equals(HexFormat.of().formatHex(digest.digest())))
                throw new IOException("Window library changed during staging");
            var backing = pending.resolveSibling(pending.getFileName().toString().replace(".pending", ".jar"));
            return Files.move(pending, backing, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                Files.deleteIfExists(pending);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static String digest(Path path) throws IOException {
        var digest = sha256();
        try (var input = new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
            input.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
