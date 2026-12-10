package potpourri;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.wm.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import com.intellij.ui.content.*;
import com.intellij.ui.content.impl.ContentManagerImpl;
import java.awt.Component;
import java.awt.Container;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import javax.swing.*;

public final class WindowHost implements ToolWindow {
    String[] services = {}, servers = {};
    Supplier<String> backgroundError = () -> null;
    Runnable beforeSnapshot = () -> {};
    BooleanSupplier hasPendingUpdates = () -> false;
    private final String id;
    private final Project project;
    private final ArrayList<java.util.function.IntConsumer> controls = new ArrayList<>();

    private void registerButton(AbstractButton button) {
        controls.add(mode -> {
            if (!button.isEnabled()) throw new IllegalStateException("Disabled control");
            if (mode == 0) {
                button.doClick(0);
                return;
            }
            Object action = button.getClientProperty(mode == 1 ? "select" : "activate");
            if (!(action instanceof Runnable handler)) throw new IllegalStateException("Unsupported service action");
            handler.run();
        });
    }
    private final DataOutputStream out;
    private ShowSettingsUtil.Session settings;
    private String validation;
    private boolean unsupported;

    private void openSettings(ShowSettingsUtil.Session session) {
        if (settings != null) throw new IllegalStateException("Another settings form is open");
        settings = session;
        validation = null;
    }

    void closeSettings() {
        var current = settings;
        settings = null;
        validation = null;
        if (current != null && !current.isClosed()) current.cancel();
    }

    void close() {
        try {
            closeSettings();
        } finally {
            com.intellij.openapi.util.Disposer.dispose(manager);
            controls.clear();
        }
    }

    private void renderSettings() throws IOException {
        var current = settings;
        unsupported = false;
        write(0, current.title());
        render(current.form(), 0);
        if (validation != null) write(1, validation);
        if (unsupported) write(1, "Some fields cannot be edited in this window. Apply is unavailable.");
        choice("Apply", !unsupported, () -> {
            try {
                current.apply();
                settings = null;
            } catch (ConfigurationException error) {
                validation = error.getMessage() == null ? "Invalid settings" : error.getMessage();
            }
        });
        choice("Cancel", true, this::closeSettings);
    }

    private int rows;
    private int bytes;

    WindowHost(String id, Project project, DataOutputStream out) {
        this.id = id;
        stripeTitle = () -> id;
        this.project = project;
        this.out = out;
        this.manager = new ContentManagerImpl(() -> false, false, project);
    }
    private volatile ToolWindowAnchor anchor = ToolWindowAnchor.LEFT;
    public ToolWindowAnchor getAnchor() { return anchor; }
    public void setAnchor(ToolWindowAnchor value, Runnable callback) {
        anchor = java.util.Objects.requireNonNull(value);
        if (callback != null) callback.run();
    }
    public String getId() { return id; }
    private volatile String title = "";
    public JComponent getComponent() { return manager.getComponent(); }
    public String getTitle() { return title; }
    public void setTitle(String value) { title = java.util.Objects.requireNonNull(value); }
    private volatile Supplier<String> stripeTitle;
    private volatile Supplier<String> shortTitle;
    private volatile String helpId;
    public String getStripeTitle() { return stripeTitle.get(); }
    public Supplier<String> getStripeTitleProvider() { return stripeTitle; }
    public void setStripeTitle(String title) {
        java.util.Objects.requireNonNull(title);
        stripeTitle = () -> title;
    }
    public void setStripeTitleProvider(Supplier<String> provider) {
        stripeTitle = java.util.Objects.requireNonNull(provider);
    }
    public Supplier<String> getStripeShortTitleProvider() { return shortTitle; }
    public void setStripeShortTitleProvider(Supplier<String> provider) {
        shortTitle = java.util.Objects.requireNonNull(provider);
    }
    public void setHelpId(String value) { helpId = java.util.Objects.requireNonNull(value); }
    public String getHelpId() { return helpId; }
    public Project getProject() { return project; }
    private boolean available = true, visible = true, stripe = true, active;
    public boolean isAvailable() { return available; }
    public boolean isVisible() { return visible; }
    public boolean isActive() { return active; }
    public boolean isShowStripeButton() { return stripe; }
    public void setShowStripeButton(boolean show) { stripe = show; }
    public void setAvailable(boolean value) {
        available = value;
        if (!value) hide(null);
    }
    public void show(Runnable callback) {
        visible = available;
        if (callback != null) callback.run();
    }
    public void hide(Runnable callback) {
        visible = active = false;
        if (callback != null) callback.run();
    }
    public void activate(Runnable callback) {
        active = available;
        show(callback);
    }
    private final ContentManager manager;
    public ContentManager getContentManager() { return manager; }

    private void write(int type, String text) throws IOException {
        byte[] value = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        if (++rows > 512 || (bytes += value.length) > 262144)
            throw new IOException("Window exceeds display limits");
        out.writeByte(type);
        out.writeInt(value.length);
        out.write(value);
    }

    private static String displayText(Component renderer, Object value) {
        if (renderer instanceof com.intellij.ui.SimpleColoredComponent colored)
            return colored.getCharSequence(false).toString();
        if (renderer instanceof JLabel label && label.getText() != null) return label.getText();
        if (renderer instanceof AbstractButton button && button.getText() != null) return button.getText();
        return String.valueOf(value);
    }

    // Use the ordinary button protocol so a tree can coexist with other controls in a tab.
    private void choice(String label, boolean enabled, Runnable choose) throws IOException {
        controls.add(mode -> {
            if (!enabled || mode != 0) throw new IllegalStateException("Invalid choice");
            choose.run();
        });
        write(enabled ? 5 : 6, label);
    }

    private <T> void renderList(JList<T> list) throws IOException {
        var model = list.getModel();
        var renderer = list.getCellRenderer();
        for (int i = 0; i < model.getSize(); i++) {
            int index = i;
            T value = model.getElementAt(i);
            boolean selected = list.isSelectedIndex(i);
            Component cell = renderer == null ? null :
                renderer.getListCellRendererComponent(list, value, i, selected, false);
            String label = displayText(cell, value);
            if (!list.isEnabled()) {
                write(2, label);
                continue;
            }
            choice((selected ? "✓ " : "") + label, cell == null || cell.isEnabled(), () -> {
                if (!list.isEnabled() || list.getModel() != model || index >= model.getSize()
                        || !java.util.Objects.equals(value, model.getElementAt(index)))
                    throw new IllegalStateException("List entry changed");
                list.setSelectedIndex(index);
            });
        }
    }

    private void renderTree(JTree tree) throws IOException {
        var model = tree.getModel();
        var renderer = tree.getCellRenderer();
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path == null) continue;
            Object node = path.getLastPathComponent();
            boolean leaf = model.isLeaf(node);
            boolean expanded = tree.isExpanded(path);
            boolean selected = tree.isPathSelected(path);
            Component cell = renderer == null ? null :
                renderer.getTreeCellRendererComponent(tree, node, selected, expanded, leaf, row, false);
            int level = path.getPathCount() - (tree.isRootVisible() ? 1 : 2);
            String prefix = "  ".repeat(Math.max(0, Math.min(32, level)))
                + (leaf ? "" : expanded ? "▾ " : "▸ ") + (selected ? "✓ " : "");
            choice(prefix + displayText(cell, node), tree.isEnabled() && (cell == null || cell.isEnabled()), () -> {
                if (!tree.isEnabled() || tree.getModel() != model || tree.getRowForPath(path) < 0)
                    throw new IllegalStateException("Tree entry changed");
                tree.setSelectionPath(path);
                if (!leaf) {
                    if (tree.isExpanded(path)) tree.collapsePath(path);
                    else tree.expandPath(path);
                }
            });
        }
    }

    private void render(Component c, int depth) throws IOException {
        if (depth > 32) throw new IOException("Too many nested controls");
        if (c == null || !c.isVisible()) return;
        if (c instanceof com.intellij.uiDesigner.core.Spacer) return;
        if (c instanceof JComponent component &&
            component.getClientProperty(ServicesWindow.Row.class) instanceof ServicesWindow.Row row) {
            String label = c instanceof JLabel text ? text.getText() : "";
            int flags = 0;
            if (c instanceof AbstractButton button) {
                registerButton(button);
                label = button.getText();
                if (button.isSelected()) flags |= 1;
                if (Boolean.TRUE.equals(button.getClientProperty("expanded"))) flags |= 2;
            }
            write(8 + row.role().ordinal(), "" + (char)row.depth() + (char)flags + (label == null ? "" : label));
        } else if (c instanceof com.intellij.ui.SimpleColoredComponent colored) {
            write(1, colored.getCharSequence(false).toString());
        } else if (c instanceof JLabel label) write(1, label.getText());
        else if (c instanceof JTextArea text && !text.isEditable()) write(1, text.getText());
        else if (c instanceof JEditorPane text && !text.isEditable() && "text/plain".equals(text.getContentType()))
            write(1, text.getText());
        else if (c instanceof JSeparator) write(3, "");
        else if (c instanceof AbstractButton button) {
            registerButton(button);
            String label = button.getText();
            if (button instanceof JToggleButton)
                label = (button.isSelected() ? "☑ " : "☐ ") + (label == null ? "" : label);
            write(button.isEnabled() ? 5 : 6, label);
            if (button instanceof com.intellij.ui.components.JBOptionButton options && options.hasOptions()) {
                choice(options.areOptionsOpen() ? "Hide options" : "More options",
                       options.isEnabled(), options::toggleOptions);
                if (options.areOptionsOpen()) {
                    if (options.hasSeparator()) write(3, "");
                    for (var option : options.getOptionButtons()) render(option, depth + 1);
                }
            }
        } else if (c instanceof JScrollPane scroll) render(scroll.getViewport().getView(), depth + 1);
        else if (c instanceof JList<?> list) renderList(list);
        else if (c instanceof JTree tree) renderTree(tree);
        else if (c instanceof JPanel || c instanceof Box || c instanceof JToolBar) {
            if (c instanceof com.intellij.openapi.actionSystem.ActionToolbar toolbar) toolbar.updateActionsImmediately();
            for (Component child : ((Container)c).getComponents()) render(child, depth + 1);
        } else {
            unsupported = true;
            write(7, c.getClass().getSimpleName());
        }
    }

    void frame(int event, String factoryClass) {
        try (var scope = ShowSettingsUtil.withWindowHost(this::openSettings)) {
            if (event == -1) {
                com.intellij.openapi.actionSystem.ActionManager.getInstance()
                    .attachWindowLoader(Thread.currentThread().getContextClassLoader());
                ToolWindowManager.getInstance(project).attachWindow(this);
                var factory = Class.forName(factoryClass, true, Thread.currentThread().getContextClassLoader()).asSubclass(ToolWindowFactory.class)
                    .getConstructor().newInstance();
                factory.init(this);
                factory.createToolWindowContent(project, this);
            } else if (event != -3) {
                controls.get(event % 512).accept(event / 512);
            }
            beforeSnapshot.run();
            if (manager.getContentCount() == 0) throw new IllegalStateException("No window content");
            controls.clear();
            rows = bytes = 0;
            if (settings != null && settings.isClosed()) settings = null;
            if (settings != null) renderSettings();
            else for (Content content : manager.getContents()) {
                write(0, content.getDisplayName());
                render(content.getComponent(), 0);
            }
            String failure = backgroundError.get();
            if (failure != null) write(8 + ServicesWindow.Role.ERROR.ordinal(), "\0\0" + failure);
            out.writeByte(255);
            out.flush();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static void main(String[] args) throws Exception {
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        var input = new DataInputStream(System.in);
        try {
            String project = Bridge.string(input);
            var host = new WindowHost(Bridge.string(input), () -> project, out);
            try {
                SwingUtilities.invokeAndWait(() -> host.frame(-1, args[0]));
                while (true) {
                    int index = input.readInt();
                    if (index < 0) break;
                    SwingUtilities.invokeAndWait(() -> host.frame(index, args[0]));
                }
            } finally {
                SwingUtilities.invokeAndWait(host::close);
            }
        } catch (EOFException closed) {
            // The editor closed the panel.
        } catch (Throwable failure) {
            for (int i=0; i<16 && failure.getCause()!=null; i++) failure=failure.getCause();
            byte[] data = failure.toString().getBytes(StandardCharsets.UTF_8);
            out.writeByte(4);
            out.writeInt(Math.min(data.length,4096));
            out.write(data,0,Math.min(data.length,4096));
            out.flush();
        }
        System.exit(0);
    }
}
