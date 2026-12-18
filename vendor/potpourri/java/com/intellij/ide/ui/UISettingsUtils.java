package com.intellij.ide.ui;

import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;

public final class UISettingsUtils {
    public static final Companion Companion = new Companion(null);
    private final UISettings settings;

    public UISettingsUtils(UISettings settings) { this.settings = Objects.requireNonNull(settings); }
    public static UISettingsUtils getInstance() { return Companion.getInstance(); }
    public static UISettingsUtils with(UISettings settings) { return Companion.with(settings); }
    public static float scaleFontSize(float size, float scale) { return Companion.scaleFontSize(size, scale); }
    public static int percentValue(float scale) { return Companion.percentValue(scale); }

    public float getCurrentIdeScale() { return settings.getCurrentIdeScale(); }
    public void setCurrentIdeScale(float scale) { settings.setCurrentIdeScale(scale); }
    public float getPresentationModeFontSize() { return scaleFontSize(editorFontSize(), settings.getPresentationModeIdeScale()); }
    public void setPresentationModeFontSize(float size) {
        settings.setPresentationModeIdeScale(Companion.presentationModeIdeScaleFromFontSize$intellij_platform_editor_ui(size));
    }
    public float getScaledConsoleFontSize() {
        return scaleFontSize(EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.CONSOLE_PLAIN).getSize2D());
    }
    public float getScaledEditorFontSize() { return scaleFontSize(editorFontSize()); }
    public float scaleFontSize(float size) { return scaleFontSize(size, getCurrentIdeScale()); }
    public float getCurrentDefaultScale() { return Companion.defaultScale(settings.getPresentationMode()); }

    private static float editorFontSize() { return EditorColorsManager.getInstance().getGlobalScheme().getEditorFontSize2D(); }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public UISettingsUtils getInstance() { return with(UISettings.getInstance()); }
        public UISettingsUtils with(UISettings settings) { return new UISettingsUtils(settings); }
        public float presentationModeIdeScaleFromFontSize$intellij_platform_editor_ui(float size) { return size / editorFontSize(); }
        public float scaleFontSize(float size, float scale) { return size * scale; }
        public int percentValue(float scale) { return Math.round(scale * 100); }
        public float defaultScale(boolean presentation) { return presentation ? 1.75f : 1f; }
    }
}
