package com.intellij.ui;

import com.intellij.openapi.ui.popup.Balloon;

public interface BalloonLayout {
    void add(Balloon balloon);
    void add(Balloon balloon, Object layoutData);
    void closeAll();
}
