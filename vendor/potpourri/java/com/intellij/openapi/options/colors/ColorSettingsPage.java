package com.intellij.openapi.options.colors;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.util.TextRange;
import java.awt.Point;
import java.util.Map;
import java.util.Objects;
import javax.swing.Icon;

public interface ColorSettingsPage extends ColorAndFontDescriptorsProvider {
    ExtensionPointName<ColorSettingsPage> EP_NAME = new ExtensionPointName<>("com.intellij.colorSettingsPage", ColorSettingsPage.class);

    Icon getIcon();
    SyntaxHighlighter getHighlighter();
    String getDemoText();
    Map<String, TextAttributesKey> getAdditionalHighlightingTagToDescriptorMap();

    default Map<String, TextAttributesKey> getAdditionalInlineElementToDescriptorMap() { return null; }
    default Map<String, ColorKey> getAdditionalHighlightingTagToColorKeyMap() { return null; }
    default PreviewCustomizer getPreviewEditorCustomizer() { return null; }
    default EditorColorsScheme customizeColorScheme(EditorColorsScheme scheme) { return Objects.requireNonNull(scheme); }

    interface PreviewCustomizer {
        TextRange addCustomizations(Editor editor, String text);
        void removeCustomizations(Editor editor);
        String getCustomizationAt(Editor editor, Point point);
    }
}
