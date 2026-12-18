package com.intellij.ui;

import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditor;
import java.awt.Color;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;

public class EditorNotificationPanel extends JPanel {
    public enum Status {
        Info("OptionPane.informationIcon"), Success("OptionPane.informationIcon"),
        Warning("OptionPane.warningIcon"), Error("OptionPane.errorIcon");

        private final String iconName;
        Status(String iconName) { this.iconName = iconName; }
        public Icon getIcon() { return UIManager.getIcon(iconName); }
    }

    private final JLabel text = new JLabel();

    private final Color override;
    private final ColorKey backgroundKey;
    private final FileEditor file;
    private final Editor editor;

    public EditorNotificationPanel() { this(Status.Info); }
    public EditorNotificationPanel(Status status) { this((FileEditor) null, status); }
    public EditorNotificationPanel(Color color) { this(color, Status.Info); }
    public EditorNotificationPanel(Color color, Status status) { this((FileEditor) null, color, null, status); }
    public EditorNotificationPanel(ColorKey key) { this(key, Status.Info); }
    public EditorNotificationPanel(ColorKey key, Status status) { this((FileEditor) null, null, key, status); }
    public EditorNotificationPanel(FileEditor file) { this(file, Status.Info); }
    public EditorNotificationPanel(FileEditor file, Status status) { this(file, null, null, status); }
    public EditorNotificationPanel(FileEditor file, Color color) { this(file, color, null); }
    public EditorNotificationPanel(FileEditor file, Color color, ColorKey key) { this(file, color, key, Status.Info); }
    public EditorNotificationPanel(Editor editor, Color color, ColorKey key) { this(editor, color, key, Status.Info); }
    public EditorNotificationPanel(FileEditor file, Color color, ColorKey key, Status status) {
        this(file, null, color, key, status);
    }
    public EditorNotificationPanel(Editor editor, Color color, ColorKey key, Status status) {
        this(null, editor, color, key, status);
    }

    private EditorNotificationPanel(FileEditor file, Editor editor, Color color, ColorKey key, Status status) {
        this.file = file;
        this.editor = editor;
        override = color;
        backgroundKey = key;
        if (color == null && key != null) color = EditorColorsManager.getInstance().getGlobalScheme().getColor(key);
        if (color != null) setBackground(color);
        text.setIcon(status == null ? null : status.getIcon());
        add(text);
    }

    public ColorKey getBackgroundColorKey() { return backgroundKey; }
    public Color getOverriddenBackgroundColor() { return override; }
    public void setText(String message) { text.setText(message); }
    public String getText() { return text.getText(); }
    public EditorNotificationPanel text(String message) { setText(message); return this; }
    public EditorNotificationPanel icon(Icon value) { text.setIcon(value); return this; }
    public EditorNotificationPanel noIcon() { return icon(null); }
    public HyperlinkLabel findLabelByName(String name) {
        for (var child : getComponents())
            if (child instanceof HyperlinkLabel action && name.equals(action.getText())) return action;
        return null;
    }
    public HyperlinkLabel createActionLabel(String label, String actionId) {
        return createActionLabel(label, actionId, true);
    }
    public HyperlinkLabel createActionLabel(String label, String actionId, boolean showInIntentions) {
        return createActionLabel(label, () -> {
            var manager = ActionManager.getInstance();
            var action = manager.getAction(actionId);
            if (action == null) return;
            var context = file != null ? file.getComponent() : editor != null ? editor.getComponent() : this;
            manager.tryToExecute(action, null, context, "EditorNotificationPanel", true);
        }, showInIntentions);
    }
    public HyperlinkLabel createActionLabel(String label, Runnable callback) {
        return createActionLabel(label, callback, true);
    }
    public HyperlinkLabel createActionLabel(String label, Runnable callback, boolean showInIntentions) {
        var action = new HyperlinkLabel(label);
        action.putClientProperty("showInIntentions", showInIntentions);
        action.addActionListener(event -> {
            if ((file == null || file.isValid()) && (editor == null || !editor.isDisposed())
                    && action.getParent() == this) callback.run();
        });
        add(action);
        return action;
    }
    public void clear() {
        removeAll();
        text.setText("");
        text.setIcon(null);
        add(text);
        revalidate();
        repaint();
    }
}
