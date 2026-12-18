package potpourri;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.awt.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import java.util.function.BooleanSupplier;
import javax.swing.*;

public final class Bridge {
    private static DataOutputStream output;
    private static boolean shown;
    private static DataInputStream answers;
    private static boolean cancelled, chooserCancelled, choicePrompts;

    /** Releases only the projected dialog created for this popup. */
    public static void dismissPopupDialog(DialogWrapper dialog) {
        WindowHost.dismissPopupDialog(dialog);
    }

    public static void closeDialog(DialogWrapper dialog, boolean accepted) {
        WindowHost.closeDialog(dialog, accepted);
    }

    public static boolean canConfirmSynchronously() {
        return SwingUtilities.isEventDispatchThread()
                && (WindowHost.activeDialogHost() != null || answers != null);
    }

    public static boolean confirm(DialogWrapper dialog, JComponent center, BooleanSupplier apply) {
        WindowHost window = WindowHost.activeDialogHost();
        if (window == null) window = WindowPool.dialogHost(dialog.bridgeOwnerProject());
        if (window != null) return window.confirm(dialog, center, apply);
        if (!dialog.isOKActionEnabled())
            throw new UnsupportedOperationException("Dialog requires changes before confirmation");
        return confirm(dialog.getTitle(), center) && apply.getAsBoolean();
    }

    public static boolean confirmMessage(Project project, String title, String message, Icon icon,
                                         String acceptText, String cancelText) {
        if (project != null && project.isDisposed()) return false;
        var active = WindowHost.activeDialogHost();
        var caller = WindowPool.callerWindowHost();
        if (active != null && caller != null && active != caller) return false;
        var window = active != null ? active : caller;
        if (window == null) {
            return SwingUtilities.isEventDispatchThread() && output != null && answers != null && !shown && !cancelled
                    && confirm(title, new JLabel(message, icon, SwingConstants.LEADING));
        }
        if (project != null && project != window.getProject()) return false;
        if (!SwingUtilities.isEventDispatchThread())
            return window.awaitConfirmation(title, message, acceptText, cancelText);
        if (!window.canOpenConfirmation()) return false;

        var center = new JLabel(message, icon, SwingConstants.LEADING);
        var dialog = new DialogWrapper(window.getProject()) {
            @Override protected JComponent createCenterPanel() { return center; }
        };
        dialog.setTitle(title);
        dialog.setOKButtonText(acceptText);
        dialog.setCancelButtonText(cancelText);
        return window.confirm(dialog, center, () -> true);
    }

    public static void show(DialogWrapper dialog, JComponent center, BooleanSupplier apply, Runnable cancel) {
        var project = dialog.bridgeOwnerProject();
        var window = WindowHost.activeDialogHost();
        if (window != null && project != null && window.getProject() != project)
            throw new IllegalStateException("Dialog belongs to a different project");
        if (window == null) window = WindowPool.dialogHost(project);
        if (window != null) {
            if (!dialog.isModal())
                throw new UnsupportedOperationException("Plugin windows do not support modeless dialogs");
            if (window.isDisposed() || !window.isVisible())
                throw new IllegalStateException("Dialog requires a visible plugin window");
            if (!window.confirm(dialog, center, apply)) cancel.run();
            return;
        }
        if (output == null) throw new IllegalStateException("Dialog unavailable outside the action");
        if (choicePrompts && !shown && !cancelled && offerChoice(dialog, center)) return;
        show(dialog.getTitle(), center);
    }

    private static boolean offerChoice(DialogWrapper dialog, JComponent center) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Dialog must run on the EDT");
        var choice = ActionDialogChoice.find(center);
        if (choice == null) return false;
        int ticket = java.util.concurrent.ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
        try {
            var payload = new ByteArrayOutputStream();
            try (var prompt = new DataOutputStream(payload)) {
                prompt.writeInt(ticket);
                writePromptText(prompt, dialog.getTitle());
                prompt.writeByte(choice.labels().size());
                for (var label : choice.labels()) writePromptText(prompt, label);
            }
            output.writeByte(8);
            payload.writeTo(output);
            output.flush();
            int receivedTicket = answers.readInt();
            int index = answers.readInt();
            var project = dialog.bridgeOwnerProject();
            if (receivedTicket != ticket || index < -1 || index >= choice.labels().size()
                    || (project != null && project.isDisposed()))
                throw new IOException("Stale or invalid dialog choice");
            if (index == -1) {
                cancelled = true;
                return true;
            }
            choice.apply(center, index);
            return false;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static boolean confirm(String title, JComponent center) {
        if (shown || cancelled || answers == null || !SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Dialog unavailable outside the action");
        byte[] preview = DialogPreview.describe(title, center).getBytes(StandardCharsets.UTF_8);
        if (preview.length == 0 || preview.length > 8192) throw new IllegalArgumentException("Invalid dialog preview");
        try {
            output.writeByte(6);
            output.writeInt(preview.length);
            output.write(preview);
            output.flush();
            int choice = answers.readUnsignedByte();
            if (choice != 0 && choice != 1) throw new IOException("Invalid dialog choice");
            cancelled = choice == 0;
            return !cancelled;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
    private static List<VirtualFile> chooseFiles(FileChooser.Request request) {
        if (shown || cancelled || answers == null || !SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("File chooser unavailable outside the action");
        var descriptor = request.descriptor();
        var options = new ArrayList<JCheckBox>();
        collectOptions(request.accessory(), options, 0, new int[1]);
        try {
            var bytes = new ByteArrayOutputStream();
            try (var data = new DataOutputStream(bytes)) {
                data.writeByte((descriptor.isChooseFiles() ? 1 : 0)
                    | (descriptor.isChooseFolders() ? 2 : 0) | (descriptor.isChooseMultiple() ? 4 : 0));
                var title = descriptor.getTitle();
                writePromptText(data, title == null || title.isBlank() ? "Choose Files" : title);
                data.writeByte(options.size());
                for (var option : options) {
                    writePromptText(data, option.getText());
                    data.writeBoolean(option.isSelected());
                }
            }
            output.writeByte(7);
            bytes.writeTo(output);
            output.flush();
            int header = answers.readUnsignedByte();
            boolean rooted = (header & ActionFileAccess.ROOTS_FLAG) != 0;
            int count = header & ~ActionFileAccess.ROOTS_FLAG;
            if (rooted && count == 0) throw new IOException("Missing file selection");
            chooserCancelled = count == 0;
            if (chooserCancelled) return List.of();
            if (count > (descriptor.isChooseMultiple() ? 32 : 1)) throw new IOException("Invalid file selection count");
            var paths = new ArrayList<Path>(count);
            for (int i = 0; i < count; i++) {
                var path = Path.of(string(answers, 4096));
                if (!path.isAbsolute()) throw new IOException("File selection must be absolute");
                paths.add(path);
            }
            var selected = new boolean[options.size()];
            for (int i = 0; i < selected.length; i++) {
                int value = answers.readUnsignedByte();
                if (value > 1) throw new IOException("Invalid file chooser option state");
                selected[i] = value == 1;
            }
            var approved = List.<Path>of();
            if (rooted) {
                int rootCount = answers.readUnsignedByte();
                if (rootCount < 1 || rootCount > ActionFileAccess.ROOT_LIMIT)
                    throw new IOException("Invalid authorized chooser root count");
                var roots = new ArrayList<Path>(rootCount);
                for (int i = 0; i < rootCount; i++) roots.add(Path.of(string(answers, 4096)));
                approved = ActionFileAccess.canonicalRoots(roots);
            }
            var files = new ArrayList<VirtualFile>(count);
            for (Path path : paths) {
                if (rooted) {
                    ActionFileAccess.require(path, approved);
                    if (!path.equals(path.toRealPath())) throw new java.nio.file.AccessDeniedException(path.toString());
                }
                var file = LocalFileSystem.getInstance().findFileByPath(path.toString());
                if (file == null || !descriptor.isFileSelectable(file))
                    throw new IllegalArgumentException("The selected file is excluded by the chooser");
                files.add(file);
            }
            ActionFileAccess.authorize(approved);
            for (int i = 0; i < selected.length; i++) {
                var option = options.get(i);
                if (option.isSelected() != selected[i]) option.doClick(0);
            }
            return files;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void writePromptText(DataOutputStream data, String text) throws IOException {
        var bytes = Objects.requireNonNull(text).getBytes(StandardCharsets.UTF_8);
        if (text.isBlank() || text.indexOf(0) >= 0 || bytes.length > 512)
            throw new IllegalArgumentException("Invalid file chooser label");
        data.writeInt(bytes.length);
        data.write(bytes);
    }

    private static void collectOptions(Component component, List<JCheckBox> options, int depth, int[] visited) {
        if (component == null || !component.isVisible()) return;
        if (depth > 16 || ++visited[0] > 128)
            throw new UnsupportedOperationException("File chooser accessory is too complex");
        if (component instanceof JCheckBox option) {
            if (!option.isEnabled() || options.size() == 4)
                throw new UnsupportedOperationException("Unsupported file chooser checkbox");
            options.add(option);
        } else if (component instanceof JPanel || component instanceof Box) {
            for (var child : ((java.awt.Container)component).getComponents())
                collectOptions(child, options, depth + 1, visited);
        } else if (!(component instanceof Box.Filler)) {
            throw new UnsupportedOperationException("Unsupported file chooser accessory: " + component.getClass().getName());
        }
    }

    private static int rows, bytes;

    static String string(DataInputStream input) throws IOException {
        return string(input, 1048576);
    }

    static String string(DataInputStream input, int limit) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > limit) throw new IOException("Invalid input length");
        byte[] data = new byte[length];
        input.readFully(data);
        return new String(data, StandardCharsets.UTF_8);
    }

    private static void row(int kind, String value) {
        byte[] data = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
        if (++rows > 512 || (bytes += data.length) > 262144)
            throw new IllegalArgumentException("Plugin output exceeds the display limit");
        try {
            output.writeByte(kind);
            output.writeInt(data.length);
            output.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void info(String title, String message) {
        begin(title);
        row(1, message);
    }

    private static void begin(String title) {
        if (shown) throw new UnsupportedOperationException("Only one dialog per action is supported");
        shown = true;
        row(0, title);
    }

    public static void show(String title, JComponent panel) {
        begin(title);
        render(panel, 0, 1);
    }

    private static void render(Component component, int depth, int labelKind) {
        if (depth > 32) throw new IllegalArgumentException("Dialog too complex");
        if (component instanceof com.intellij.uiDesigner.core.Spacer) return;
        if (component instanceof JLabel label) row(labelKind, label.getText());
        else if (component instanceof JTextArea text && !text.isEditable()) row(labelKind, text.getText());
        else if (component instanceof JSeparator) row(3, "");
        else if (component instanceof JScrollPane scroll) render(scroll.getViewport().getView(), depth + 1, labelKind);
        else if (component instanceof JSplitPane split) {
            if (split.getLeftComponent() != null) render(split.getLeftComponent(), depth + 1, labelKind);
            if (split.getRightComponent() != null) render(split.getRightComponent(), depth + 1, labelKind);
        } else if (component instanceof JComboBox<?> combo && !combo.isEditable()) {
            renderCombo(combo, depth + 1);
        } else if (component instanceof JList<?> list) {
            for (int i = 0; i < list.getModel().getSize(); i++)
                row(2, String.valueOf(list.getModel().getElementAt(i)));
        } else if (component instanceof JPanel || component instanceof Box) {
            for (Component child : ((java.awt.Container) component).getComponents())
                render(child, depth + 1, labelKind);
        } else throw new UnsupportedOperationException("Unsupported Swing control: " +
                (component == null ? "null" : component.getClass().getName()));
    }

    private static <T> void renderCombo(JComboBox<T> combo, int depth) {
        var model = combo.getModel();
        int size = model.getSize();
        if (size > 512) throw new IllegalArgumentException("Dialog has too many choices");
        var options = new java.util.Vector<T>(size);
        for (int i = 0; i < size; i++) options.add(model.getElementAt(i));
        var list = new JList<T>(options);
        list.setFont(combo.getFont());
        list.setForeground(combo.getForeground());
        list.setBackground(combo.getBackground());
        var renderer = combo.getRenderer();
        for (int i = 0; i < size; i++) {
            var cell = renderer.getListCellRendererComponent(list, options.get(i), i, false, false);
            render(cell, depth, 2);
        }
    }

    static String[][] readBindings(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > 512) throw new IOException("Invalid extension count");
        var pairs = new String[count][2];
        for (var pair : pairs) {
            pair[0] = string(input);
            pair[1] = string(input);
        }
        return pairs;
    }

    static void installBindings(ClassLoader loader, String[][] pairs) {
        var disabledPlugins = new HashSet<String>();
        for (var pair : pairs) {
            String name = pair[0];
            if (ActionFileTypes.isBinding(name)) continue;
            if (name.equals("@disabledPlugin")) disabledPlugins.add(pair[1]);
            else if (name.startsWith("@projectExtensionPoint:"))
                com.intellij.openapi.extensions.ExtensionPointName.declareProjectPoint(
                        loader, name.substring("@projectExtensionPoint:".length()), pair[1]);
            else if (name.startsWith("@registryKey:") || name.startsWith("@advancedSetting:")
                    || name.startsWith("@applicationService:") || name.startsWith("@projectService:")
                    || name.startsWith("@moduleService:") || name.startsWith("@projectListener:") || name.startsWith("@projectConfigurable:")
                    || name.startsWith("@applicationConfigurable:") || name.startsWith("@activeContentModule:")
                    || name.startsWith("@activeLegacyFragment:") || name.startsWith("@parserDefinition:")
                    || name.startsWith("@lang.ast.factory:") || name.startsWith("@psi.referenceContributor:")
                    || name.startsWith("@com.intellij.lang.psiStructureViewFactory:")
                    || name.startsWith("@com.intellij.lang.syntaxHighlighterFactory:")
                    || name.startsWith("@com.intellij.lang.syntaxHighlighter:")
                    || name.startsWith("@com.intellij.typedHandler:")
                    || name.startsWith("@com.intellij.multiHostInjector:")
                    || name.startsWith("@com.intellij.lang.foldingBuilder:")
                    || name.startsWith("@com.intellij.lang.braceMatcher:")
                    || name.startsWith("@com.intellij.lang.formatter:")
                    || name.startsWith("@com.intellij.lang.elementManipulator:")
                    || name.startsWith("@com.intellij.referenceProviderType:")
                    || name.startsWith("@com.intellij.syntax.elementTypeConverter:")
                    || name.startsWith("@com.intellij.completion.contributor:"))
                com.intellij.openapi.application.ApplicationManager.bindService(loader, name, pair[1]);
            else com.intellij.openapi.extensions.ExtensionPointName.declare(loader, name, pair[1]);
        }
        com.intellij.ide.plugins.PluginManagerCore.setDisabledPlugins(loader, disabledPlugins);
        com.intellij.openapi.application.ApplicationManager.bindActionDescriptor(loader);
    }

    /** Select declaration metadata without loading a parser or manufacturing a PSI tree. */
    public static String declaredParserDefinition(com.intellij.openapi.fileTypes.FileType type) {
        if (!(type instanceof com.intellij.openapi.fileTypes.LanguageFileType languageType)) return null;
        return com.intellij.lang.LanguageParserDefinitions.INSTANCE.declaredClassName(languageType.getLanguage());
    }

    record EditorInput(String projectName, String path, int[] anchors, int[] heads, int primary, Snapshot file) {
        EditorSnapshot create(Project project, boolean writable) {
            return new EditorSnapshot(file, project, path, anchors, heads, primary, writable);
        }
    }

    static EditorInput readEditor(DataInputStream input, int version) throws IOException {
        if (version != 0x4a5a0001 && version != 0x4a5a0002 && version != 0x4a5a0003)
            throw new IOException("Wrong protocol version");
        String projectName = string(input);
        boolean legacy = version == 0x4a5a0001;
        String path = legacy ? "" : string(input);
        int count = legacy ? 1 : input.readInt();
        int primary = legacy ? 0 : input.readInt();
        if (count < 1 || count > 4096 || primary < 0 || primary >= count) throw new IOException("Invalid caret list");
        int[] anchors = new int[count], heads = new int[count];
        for (int i = 0; i < count; i++) {
            anchors[i] = input.readInt();
            heads[i] = legacy ? anchors[i] : input.readInt();
        }
        return new EditorInput(projectName, path, anchors, heads, primary, Snapshot.read(input));
    }

    public static void main(String[] args) throws Exception {
        output = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        ActionFileAccess.enterActionWorker();
        boolean separate = args.length > 4 && args[4].equals("--snapshot-file");
        try (var actionPlugin = PluginClassLoader.forAction(args);
             DataInputStream input = new DataInputStream(new BufferedInputStream(
                separate ? new FileInputStream("snapshot") : System.in))) {
            answers = separate ? new DataInputStream(System.in) : input;
            int marker = input.readInt();
            String[][] bindings = marker == 0x4a5a4558 ? readBindings(input) : new String[0][];
            int wireVersion = marker == 0x4a5a4558 ? input.readInt() : marker;
            choicePrompts = separate && (wireVersion == 0x4a5a0102 || wireVersion == 0x4a5a0103);
            int version = choicePrompts ? wireVersion - 0x100 : wireVersion;
            var snapshot = readEditor(input, version);
            var editorHolder = new EditorSnapshot[1];
            boolean filePrompts = separate && args.length > 5 && args[5].equals("--file-prompts");
            ClassLoader actionLoader = actionPlugin == null
                ? Thread.currentThread().getContextClassLoader() : actionPlugin;
            ActionQueue.run(() -> {
                try {
                    var loader = Thread.currentThread().getContextClassLoader();
                    installBindings(loader, bindings);
                    var declaredType = ActionQueue.declaredFileType(snapshot.path());
                    var editor = new EditorSnapshot(snapshot.file(), snapshot::projectName, snapshot.path(),
                            snapshot.anchors(), snapshot.heads(), snapshot.primary(), version == 0x4a5a0003, declaredType);
                    ActionQueue.bindReadProject(editor.getProject());
                    editorHolder[0] = editor;
                    var constructor = Class.forName(args[0], true, loader).asSubclass(AnAction.class)
                        .getDeclaredConstructor();
                    if (!constructor.trySetAccessible()) throw new IllegalAccessException(args[0]);
                    var action = constructor.newInstance();
                    ActionManager.getInstance().registerAction(args.length > 1 ? args[1] : args[0], action,
                        com.intellij.openapi.extensions.PluginId.getId(args.length > 3 ? args[3] : ""));
                    if (args.length > 2) action.getTemplatePresentation().setText(args[2]);
                    var event = AnActionEvent.createFromAnAction(action, null, "JzediActionPicker", editor);
                    action.update(event);
                    if (!event.getPresentation().isEnabledAndVisible())
                        throw new IllegalStateException("Action unavailable for the current editor selection");
                    action.actionPerformed(event);
                } catch (ReflectiveOperationException error) {
                    throw new IllegalArgumentException(error);
                }
            }, filePrompts ? Bridge::chooseFiles : null, actionLoader, bindings);
            var editor = editorHolder[0];
            if (!cancelled && !chooserCancelled && !shown && !editor.changed() && version != 0x4a5a0003)
                throw new UnsupportedOperationException("Action produced no supported dialog");
            if (!cancelled && !chooserCancelled) editor.writeChanges(output);
            output.writeByte(255);
        } catch (Throwable failure) {
            while (failure.getCause() != null && failure.getCause() != failure) failure = failure.getCause();
            row(4, failure.toString());
        }
        output.flush();
        System.exit(0);
    }
}
