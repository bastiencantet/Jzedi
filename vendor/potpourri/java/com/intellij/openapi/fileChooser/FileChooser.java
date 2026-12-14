package com.intellij.openapi.fileChooser;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.Consumer;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileFilter;

public final class FileChooser {
    @FunctionalInterface
    public interface Host {
        List<VirtualFile> select(Request request);
    }

    public record Request(FileChooserDescriptor descriptor, Component parent, Project project,
                          List<VirtualFile> initiallySelected, JComponent accessory) {
        public Request {
            Objects.requireNonNull(descriptor);
            initiallySelected = List.copyOf(initiallySelected);
        }
    }

    private record Scope(Host host, Scope previous) {}
    private static final ThreadLocal<Scope> HOST = new ThreadLocal<>();
    private FileChooser() {}

    public static AutoCloseable withHost(Host host) {
        requireEdt();
        Objects.requireNonNull(host);
        var scope = new Scope(host, HOST.get());
        HOST.set(scope);
        return () -> {
            requireEdt();
            if (HOST.get() != scope) throw new IllegalStateException("File chooser hosts must close in reverse order");
            if (scope.previous() == null) HOST.remove();
            else HOST.set(scope.previous());
        };
    }

    public static boolean isAvailable() { return HOST.get() != null || !GraphicsEnvironment.isHeadless(); }

    public static VirtualFile chooseFile(FileChooserDescriptor descriptor, Project project, VirtualFile toSelect) {
        return chooseFile(descriptor, (Component)null, project, toSelect);
    }

    public static VirtualFile chooseFile(FileChooserDescriptor descriptor, Component parent, Project project, VirtualFile toSelect) {
        if (descriptor.isChooseMultiple()) throw new IllegalArgumentException("Expected a single-file descriptor");
        var files = chooseFiles(descriptor, parent, project, toSelect);
        return files.length == 0 ? null : files[0];
    }

    public static VirtualFile[] chooseFiles(FileChooserDescriptor descriptor, Project project, VirtualFile toSelect) {
        return chooseFiles(descriptor, (Component)null, project, toSelect);
    }

    public static VirtualFile[] chooseFiles(FileChooserDescriptor descriptor, Component parent, Project project, VirtualFile toSelect) {
        return select(new Request(descriptor, parent, project, toSelect == null ? List.of() : List.of(toSelect), null));
    }

    public static void chooseFile(FileChooserDescriptor descriptor, Project project, VirtualFile toSelect,
                                  Consumer<? super VirtualFile> consumer) {
        chooseFile(descriptor, project, null, toSelect, consumer);
    }

    public static void chooseFile(FileChooserDescriptor descriptor, Project project, Component parent, VirtualFile toSelect,
                                  Consumer<? super VirtualFile> consumer) {
        Objects.requireNonNull(consumer);
        var chosen = chooseFile(descriptor, parent, project, toSelect);
        if (chosen != null) consumer.consume(chosen);
    }

    public static void chooseFiles(FileChooserDescriptor descriptor, Project project, VirtualFile toSelect,
                                   Consumer<? super List<VirtualFile>> consumer) {
        chooseFiles(descriptor, project, null, toSelect, consumer);
    }

    public static void chooseFiles(FileChooserDescriptor descriptor, Project project, Component parent, VirtualFile toSelect,
                                   Consumer<? super List<VirtualFile>> consumer) {
        Objects.requireNonNull(consumer);
        requireEdt();
        if (HOST.get() == null && potpourri.WindowPool.deferSettingsFileChoice(descriptor, project, consumer))
            return;
        var chosen = chooseFiles(descriptor, parent, project, toSelect);
        if (chosen.length != 0) consumer.consume(List.of(chosen));
    }

    public static VirtualFile[] select(Request request) {
        requireEdt();
        potpourri.ActionFileAccess.revokeChooserRoots();
        boolean accepted = false;
        try {
            var files = selectValidated(request);
            accepted = files.length > 0;
            return files;
        } finally {
            if (!accepted) potpourri.ActionFileAccess.revokeChooserRoots();
        }
    }

    private static VirtualFile[] selectValidated(Request request) {
        if (request.project() != null && request.project().isDisposed()) return VirtualFile.EMPTY_ARRAY;
        var host = HOST.get();
        List<VirtualFile> result = host == null ? selectInSwing(request) : host.host().select(request);
        var selected = List.copyOf(Objects.requireNonNull(result));
        if (request.project() != null && request.project().isDisposed()) return VirtualFile.EMPTY_ARRAY;
        if (!selectable(request.descriptor(), selected)) {
            throw new IllegalArgumentException("File chooser returned a selection excluded by its descriptor");
        }
        var files = selected.toArray(VirtualFile[]::new);
        if (files.length != 0) {
            try {
                request.descriptor().validateSelectedFiles(files.clone());
            } catch (RuntimeException failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalArgumentException(failure.getMessage(), failure);
            }
        }
        return files;
    }

    private static boolean selectable(FileChooserDescriptor descriptor, List<VirtualFile> files) {
        return (descriptor.isChooseMultiple() || files.size() <= 1)
                && files.stream().allMatch(file -> file.isValid() && file.isInLocalFileSystem() && descriptor.isFileSelectable(file));
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("File selection requires the Swing event dispatch thread");
    }

    public static JFileChooser createSwingChooser(Request request) {
        requireEdt();
        var chooser = new JFileChooser();
        var descriptor = request.descriptor();
        chooser.setDialogTitle(descriptor.getTitle());
        chooser.setMultiSelectionEnabled(descriptor.isChooseMultiple());
        chooser.setFileSelectionMode(descriptor.isChooseFolders()
                ? (descriptor.isChooseFiles() ? JFileChooser.FILES_AND_DIRECTORIES : JFileChooser.DIRECTORIES_ONLY)
                : JFileChooser.FILES_ONLY);
        chooser.setAccessory(request.accessory());
        var fs = LocalFileSystem.getInstance();
        chooser.setFileFilter(new FileFilter() {
            @Override public boolean accept(File file) {
                var candidate = fs.findFileByIoFile(file);
                return candidate != null && descriptor.isFileVisible(candidate, !chooser.isFileHidingEnabled());
            }
            @Override public String getDescription() { return "Supported files"; }
        });
        chooser.setAcceptAllFileFilterUsed(false);

        var initial = request.initiallySelected().stream().filter(VirtualFile::isInLocalFileSystem)
                .map(file -> new File(file.getPath())).toArray(File[]::new);
        if (initial.length > 0) {
            if (descriptor.isChooseMultiple()) chooser.setSelectedFiles(initial);
            else chooser.setSelectedFile(initial[0]);
        }
        return chooser;
    }

    private static List<VirtualFile> selectInSwing(Request request) {
        if (!isAvailable()) throw new UnsupportedOperationException("The headless bridge needs a file selection host");
        var chooser = createSwingChooser(request);
        var parent = request.parent() != null ? request.parent()
                : KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return List.of();

        var selected = new ArrayList<VirtualFile>();
        var paths = request.descriptor().isChooseMultiple() ? chooser.getSelectedFiles() : new File[]{chooser.getSelectedFile()};
        var fs = LocalFileSystem.getInstance();
        for (var path : paths) {
            var file = path == null ? null : fs.findFileByIoFile(path);
            if (file == null) throw new IllegalArgumentException("The selected file is no longer available");
            selected.add(file);
        }
        return selected;
    }
}
