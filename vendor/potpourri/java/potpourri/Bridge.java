package potpourri;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.awt.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.function.BooleanSupplier;
import javax.swing.*;

public final class Bridge {
    private static DataOutputStream output;
    private static boolean shown;
    private static DataInputStream answers;
    private static boolean cancelled;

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
        render(panel);
    }

    private static void render(Component component) {
        if (component instanceof com.intellij.uiDesigner.core.Spacer) return;
        if (component instanceof JLabel label) row(1, label.getText());
        else if (component instanceof JTextArea text && !text.isEditable()) row(1, text.getText());
        else if (component instanceof JSeparator) row(3, "");
        else if (component instanceof JScrollPane scroll) render(scroll.getViewport().getView());
        else if (component instanceof JList<?> list) {
            for (int i = 0; i < list.getModel().getSize(); i++)
                row(2, String.valueOf(list.getModel().getElementAt(i)));
        } else if (component instanceof JPanel || component instanceof Box) {
            for (Component child : ((java.awt.Container) component).getComponents()) render(child);
        } else throw new UnsupportedOperationException("Unsupported Swing control: " +
                (component == null ? "null" : component.getClass().getName()));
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
            else if (name.startsWith("@registryKey:") || name.startsWith("@advancedSetting:")
                    || name.startsWith("@applicationService:") || name.startsWith("@projectService:")
                    || name.startsWith("@moduleService:") || name.startsWith("@projectListener:") || name.startsWith("@projectConfigurable:")
                    || name.startsWith("@applicationConfigurable:") || name.startsWith("@activeContentModule:")
                    || name.startsWith("@activeLegacyFragment:"))
                com.intellij.openapi.application.ApplicationManager.bindService(loader, name, pair[1]);
            else com.intellij.openapi.extensions.ExtensionPointName.declare(loader, name, pair[1]);
        }
        com.intellij.ide.plugins.PluginManagerCore.setDisabledPlugins(loader, disabledPlugins);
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
        boolean separate = args.length > 4 && args[4].equals("--snapshot-file");
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(
                separate ? new FileInputStream("snapshot") : System.in))) {
            answers = separate ? new DataInputStream(System.in) : input;
            int marker = input.readInt();
            String[][] bindings = marker == 0x4a5a4558 ? readBindings(input) : new String[0][];
            int version = marker == 0x4a5a4558 ? input.readInt() : marker;
            var snapshot = readEditor(input, version);
            var editorHolder = new EditorSnapshot[1];
            ActionQueue.run(() -> {
                try {
                    var loader = Thread.currentThread().getContextClassLoader();
                    installBindings(loader, bindings);
                    var declaredType = ActionFileTypes.resolve(snapshot.path(), bindings, loader);
                    var editor = new EditorSnapshot(snapshot.file(), snapshot::projectName, snapshot.path(),
                            snapshot.anchors(), snapshot.heads(), snapshot.primary(), version == 0x4a5a0003, declaredType);
                    editorHolder[0] = editor;
                    var constructor = Class.forName(args[0]).asSubclass(AnAction.class).getDeclaredConstructor();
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
            });
            var editor = editorHolder[0];
            if (!cancelled && !shown && !editor.changed() && version != 0x4a5a0003)
                throw new UnsupportedOperationException("Action produced no supported dialog");
            if (!cancelled) editor.writeChanges(output);
            output.writeByte(255);
        } catch (Throwable failure) {
            while (failure.getCause() != null && failure.getCause() != failure) failure = failure.getCause();
            row(4, failure.toString());
        }
        output.flush();
        System.exit(0);
    }
}
