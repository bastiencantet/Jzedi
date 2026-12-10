package com.intellij.ui.dsl.builder;

import javax.swing.JComponent;

public interface Placeholder extends CellBase {
    Placeholder align(Align alignment);
    void setComponent(JComponent component);
}
