package com.intellij.ui.dsl.builder;

public interface ButtonsGroup extends RowsRange {
    @Override ButtonsGroup visible(boolean visible);
    @Override ButtonsGroup enabled(boolean enabled);
}
