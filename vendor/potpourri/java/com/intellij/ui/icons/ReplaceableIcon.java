package com.intellij.ui.icons;

import javax.swing.Icon;

public interface ReplaceableIcon extends Icon {
    default Icon replaceBy(IconReplacer replacer) { return this; }
}
