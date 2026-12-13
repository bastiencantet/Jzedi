package com.intellij.openapi.fileChooser;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import java.awt.Component;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Objects;
import javax.swing.SwingUtilities;

public interface FileSaverDialog {
    VirtualFileWrapper save(VirtualFile baseDir, String filename);
    VirtualFileWrapper save(Path baseDir, String filename);

    default VirtualFileWrapper save(String filename) { return save((Path)null, filename); }

    record Request(FileSaverDescriptor descriptor, Project project, Component parent, Path baseDir, String filename) {}

    @FunctionalInterface
    interface Writer {
        void commit(byte[] content) throws IOException;
    }

    record Destination(String name, boolean exists, Writer writer) {
        public Destination {
            if (!isLeafName(name)) throw new IllegalArgumentException("Expected a single save filename");
            Objects.requireNonNull(writer);
        }
    }

    @FunctionalInterface
    interface Host {
        Destination select(Request request);
        default boolean confirmOverwrite(Request request, Destination destination) { return false; }
    }

    static AutoCloseable withHost(Host host) { return HostedFileSaverDialog.withHost(host); }

    static boolean isLeafName(String name) {
        return name != null && !name.isBlank() && !name.equals(".") && !name.equals("..")
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf(':') < 0
                && name.chars().noneMatch(Character::isISOControl);
    }
}

final class HostedFileSaverDialog implements FileSaverDialog {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final ThreadLocal<Scope> HOST = new ThreadLocal<>();
    private record Scope(Host host, Scope previous) {}

    private final FileSaverDescriptor descriptor;
    private final Project project;
    private final Component parent;

    HostedFileSaverDialog(FileSaverDescriptor descriptor, Project project, Component parent) {
        this.descriptor = Objects.requireNonNull(descriptor);
        this.project = project;
        this.parent = parent;
    }

    static AutoCloseable withHost(Host host) {
        requireEdt();
        var scope = new Scope(Objects.requireNonNull(host), HOST.get());
        HOST.set(scope);
        return () -> {
            requireEdt();
            if (HOST.get() != scope) throw new IllegalStateException("File saver hosts must close in reverse order");
            if (scope.previous() == null) HOST.remove();
            else HOST.set(scope.previous());
        };
    }

    @Override public VirtualFileWrapper save(VirtualFile baseDir, String filename) {
        return save(baseDir == null || !baseDir.isInLocalFileSystem() ? null : baseDir.toNioPath(), filename);
    }

    @Override public VirtualFileWrapper save(Path baseDir, String filename) {
        requireEdt();
        if (filename != null && !FileSaverDialog.isLeafName(filename))
            throw new IllegalArgumentException("Expected a single suggested filename");
        var scope = HOST.get();
        if (scope == null || (project != null && project.isDisposed())) return null;
        var request = new Request(descriptor, project, parent, baseDir, filename);
        var chosen = scope.host().select(request);
        if (chosen == null || !descriptor.acceptsName(chosen.name())) return null;
        if (chosen.exists() && !scope.host().confirmOverwrite(request, chosen)) return null;
        if (!isActive(scope)) return null;

        var file = new VirtualFile() {
            private boolean opened;
            private boolean committed;
            @Override public String getPath() { return chosen.name(); }
            @Override public boolean isInLocalFileSystem() { return false; }
            @Override public boolean exists() { return chosen.exists() || committed; }
            @Override public boolean isWritable() { return isActive(scope) && !opened; }

            @Override public OutputStream getOutputStream(Object requestor, long stamp, long timestamp) throws IOException {
                if (!isWritable()) throw new IOException("The save destination is unavailable");
                opened = true;
                return new OutputStream() {
                    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    private boolean closed;
                    private boolean failed;

                    private void reserve(int length) throws IOException {
                        if (closed || failed || !isActive(scope) || length > MAX_BYTES - bytes.size()) {
                            failed = true;
                            throw new IOException("The save destination expired or exceeded its byte limit");
                        }
                    }

                    @Override public void write(int value) throws IOException {
                        reserve(1);
                        bytes.write(value);
                    }

                    @Override public void write(byte[] source, int offset, int length) throws IOException {
                        Objects.checkFromIndexSize(offset, length, source.length);
                        reserve(length);
                        bytes.write(source, offset, length);
                    }

                    @Override public void close() throws IOException {
                        if (closed) return;
                        closed = true;
                        if (failed) return;
                        if (!isActive(scope)) throw new IOException("The save destination expired");
                        chosen.writer().commit(bytes.toByteArray());
                        committed = true;
                    }
                };
            }
        };
        return new VirtualFileWrapper(file, () -> isActive(scope));
    }

    private boolean isActive(Scope scope) {
        return HOST.get() == scope && (project == null || !project.isDisposed());
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("File saving requires the Swing event dispatch thread");
    }
}
