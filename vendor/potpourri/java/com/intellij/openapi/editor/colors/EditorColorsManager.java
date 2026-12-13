package com.intellij.openapi.editor.colors;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.util.messages.Topic;
import java.awt.Color;
import javax.swing.UIManager;

public abstract class EditorColorsManager {
    public static final Topic<EditorColorsListener> TOPIC =
            new Topic<>(EditorColorsListener.class, Topic.BroadcastDirection.TO_DIRECT_CHILDREN);

    private static final class SwingColorsManager extends EditorColorsManager {}

    public static EditorColorsManager getInstance() {
        return ApplicationManager.getApplication().getService(SwingColorsManager.class);
    }

    private final Application owner = ApplicationManager.getApplication();
    private final EditorColorsScheme defaultScheme = new EditorColorsScheme() {
        public String getName() { return "Swing"; }
        public Color getDefaultForeground() { return UIManager.getColor("TextArea.foreground"); }
        public Color getDefaultBackground() { return UIManager.getColor("TextArea.background"); }
        @Override public TextAttributes getAttributes(TextAttributesKey key) {
            for (var candidate = key; candidate != null; candidate = candidate.getFallbackAttributeKey()) {
                if (UIManager.get(candidate.getExternalName()) instanceof TextAttributes attributes) {
                    return attributes.clone();
                }
            }
            return EditorColorsScheme.super.getAttributes(key);
        }
    };

    private volatile EditorColorsScheme scheme = defaultScheme;

    public EditorColorsScheme getGlobalScheme() { return scheme; }

    public void setGlobalScheme(EditorColorsScheme value) {
        var next = value == null ? defaultScheme : value;
        if (owner.isDisposed() || scheme == next) return;
        scheme = next;
        owner.getMessageBus().syncPublisher(TOPIC).globalSchemeChange(next);
    }
}
