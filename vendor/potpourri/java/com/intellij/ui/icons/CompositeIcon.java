package com.intellij.ui.icons;

import javax.swing.Icon;

public interface CompositeIcon extends Icon, ReplaceableIcon {
    int getIconCount();
    Icon getIcon(int index);
}
