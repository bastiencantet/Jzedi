package com.intellij.ui;

import javax.swing.Icon;

public interface ColoredTextContainer {
    void append(String fragment, SimpleTextAttributes attributes);
    void append(String fragment, SimpleTextAttributes attributes, boolean mainText);
    void append(String fragment, SimpleTextAttributes attributes, Object tag);
    void setIcon(Icon icon);
    void setToolTipText(String text);
    Icon getIcon();
    void clear();
}
