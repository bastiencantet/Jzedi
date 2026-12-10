package com.intellij.openapi.editor.ex;

import com.intellij.openapi.editor.ScrollingModel;
import com.intellij.openapi.editor.event.VisibleAreaListener;
import java.awt.Rectangle;

public interface ScrollingModelEx extends ScrollingModel {
    Rectangle getVisibleArea();
    int getVerticalScrollOffset();
    void scrollVertically(int offset);
    void addVisibleAreaListener(VisibleAreaListener listener);
    void disableAnimation();
    void enableAnimation();
}
