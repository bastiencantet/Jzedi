package com.intellij.ui.icons;

import java.util.List;
import javax.swing.Icon;

public interface RowIcon extends CompositeIcon, DarkIconProvider {
    enum Alignment { TOP, CENTER, BOTTOM }
    void setIcon(Icon icon, int index);
    List<Icon> getAllIcons();
}
