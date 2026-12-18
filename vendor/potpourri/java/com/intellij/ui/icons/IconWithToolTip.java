package com.intellij.ui.icons;

import javax.swing.Icon;

public interface IconWithToolTip extends Icon {
    String getToolTip(boolean composite);
}
