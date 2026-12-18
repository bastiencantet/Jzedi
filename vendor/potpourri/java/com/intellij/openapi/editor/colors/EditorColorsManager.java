package com.intellij.openapi.editor.colors;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.util.messages.Topic;
import java.awt.Color;
import java.util.concurrent.ConcurrentHashMap;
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
        private final ConcurrentHashMap<ColorKey, Color> colors = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<TextAttributesKey, TextAttributes> attributesByKey = new ConcurrentHashMap<>();

        public String getName() { return "Swing"; }

        @Override public Color getColor(ColorKey key) {
            for (var candidate = key; candidate != null; candidate = candidate.getFallbackColorKey()) {
                var color = colors.get(candidate);
                if (color != null) return color;
            }
            return EditorColorsScheme.super.getColor(key);
        }

        @Override public void setColor(ColorKey key, Color color) {
            if (color == null) colors.remove(key);
            else colors.put(key, color);
        }

        @Override public void setAttributes(TextAttributesKey key, TextAttributes attributes) {
            if (attributes == null) attributesByKey.remove(key);
            else attributesByKey.put(key, attributes.clone());
        }

        public Color getDefaultForeground() { return UIManager.getColor("TextArea.foreground"); }
        public Color getDefaultBackground() { return UIManager.getColor("TextArea.background"); }
        @Override public TextAttributes getAttributes(TextAttributesKey key) { return getAttributes(key, true); }
        @Override public TextAttributes getAttributes(TextAttributesKey key, boolean useDefaults) {
            for (var candidate = key; candidate != null; candidate = candidate.getFallbackAttributeKey()) {
                var assigned = attributesByKey.get(candidate);
                if (assigned != null) return assigned.clone();
                if (UIManager.get(candidate.getExternalName()) instanceof TextAttributes attributes) return attributes.clone();
            }
            return useDefaults ? EditorColorsScheme.super.getAttributes(key) : null;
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
