package com.intellij.openapi.actionSystem.toolbarLayout;

import com.intellij.openapi.actionSystem.ActionToolbar;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.List;

public interface ToolbarLayoutStrategy {
    List<Rectangle> calculateBounds(ActionToolbar toolbar);
    Dimension calcPreferredSize(ActionToolbar toolbar);
    Dimension calcMinimumSize(ActionToolbar toolbar);
}
