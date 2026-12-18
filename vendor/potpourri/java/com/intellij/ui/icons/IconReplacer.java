package com.intellij.ui.icons;

import javax.swing.Icon;

public interface IconReplacer {
    default Icon replaceIcon(Icon icon) {
        return icon instanceof ReplaceableIcon replaceable ? replaceable.replaceBy(this) : icon;
    }
}
