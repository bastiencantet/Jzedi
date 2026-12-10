package com.intellij.ui.dsl.builder;

public interface AlignY extends Align {
    enum FILL implements AlignY { INSTANCE }
    enum TOP implements AlignY { INSTANCE }
    enum BOTTOM implements AlignY { INSTANCE }
}
