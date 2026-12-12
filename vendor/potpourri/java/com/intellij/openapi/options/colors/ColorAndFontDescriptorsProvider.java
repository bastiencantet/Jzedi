package com.intellij.openapi.options.colors;

import com.intellij.openapi.extensions.ExtensionPointName;

public interface ColorAndFontDescriptorsProvider {
    ExtensionPointName<ColorAndFontDescriptorsProvider> EP_NAME =
            new ExtensionPointName<>("com.intellij.colorAndFontDescriptorProvider", ColorAndFontDescriptorsProvider.class);

    AttributesDescriptor[] getAttributeDescriptors();
    ColorDescriptor[] getColorDescriptors();
    String getDisplayName();
}
