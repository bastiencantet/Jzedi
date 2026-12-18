package com.intellij.openapi.ui;

import java.awt.Component;

public interface Splittable {
    float getMinProportion(boolean first);
    void setProportion(float value);
    boolean getOrientation();
    void setOrientation(boolean vertical);
    Component asComponent();
    void setDragging(boolean dragging);
}
