package com.intellij.openapi.fileChooser.ex;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDialog;
import com.intellij.openapi.fileChooser.PathChooserDialog;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.Consumer;
import java.awt.Component;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JPanel;

public class FileChooserDialogImpl extends DialogWrapper implements FileChooserDialog, PathChooserDialog {
    protected final FileChooserDescriptor myChooserDescriptor;
    private final Component parent;
    private final Project project;
    private Boolean lastSelectionAccepted;

    public FileChooserDialogImpl(FileChooserDescriptor descriptor, Project project) {
        this(descriptor, null, project);
    }

    public FileChooserDialogImpl(FileChooserDescriptor descriptor, Component parent) {
        this(descriptor, parent, null);
    }

    public FileChooserDialogImpl(FileChooserDescriptor descriptor, Component parent, Project project) {
        super(project);
        myChooserDescriptor = Objects.requireNonNull(descriptor);
        this.project = project;
        this.parent = parent;
        setTitle(Objects.requireNonNullElse(descriptor.getTitle(), "Choose Files"));
    }

    @Override public VirtualFile[] choose(Project owner, VirtualFile... toSelect) {
        lastSelectionAccepted = false;
        var files = FileChooser.select(request(owner == null ? project : owner, List.of(toSelect)));
        lastSelectionAccepted = files.length != 0;
        return files;
    }

    @Override public void choose(VirtualFile toSelect, Consumer<? super List<VirtualFile>> consumer) {
        Objects.requireNonNull(consumer);
        var files = choose(toSelect, project);
        if (files.length != 0) consumer.consume(List.of(files));
    }

    @Override public boolean showAndGet() { return choose(project).length != 0; }
    @Override public boolean isOK() { return lastSelectionAccepted == null ? super.isOK() : lastSelectionAccepted; }
    @Override public int getExitCode() {
        return lastSelectionAccepted == null ? super.getExitCode() : lastSelectionAccepted ? OK_EXIT_CODE : CANCEL_EXIT_CODE;
    }

    @Override protected JComponent createCenterPanel() {
        return FileChooser.createSwingChooser(request(project, List.of()));
    }

    protected JComponent createSouthPanel() { return new JPanel(); }

    private FileChooser.Request request(Project owner, List<VirtualFile> initial) {
        var accessory = createSouthPanel();
        return new FileChooser.Request(myChooserDescriptor, parent, owner, initial, accessory);
    }
}
