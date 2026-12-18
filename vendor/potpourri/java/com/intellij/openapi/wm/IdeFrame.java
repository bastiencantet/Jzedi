package com.intellij.openapi.wm;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.project.Project;
import com.intellij.ui.BalloonLayout;
import java.awt.Rectangle;
import javax.swing.JComponent;

public interface IdeFrame {
    DataKey<IdeFrame> KEY = DataKey.create("IdeFrame");
    StatusBar getStatusBar();
    Rectangle suggestChildFrameBounds();
    Project getProject();
    void setFrameTitle(String title);
    JComponent getComponent();
    BalloonLayout getBalloonLayout();
    default boolean isInFullScreen() { return false; }
    default void notifyProjectActivation() {}
}
