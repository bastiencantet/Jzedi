package com.intellij.ui.dsl.builder;

public interface RowsRange extends CellBase {
    RowsRange visible(boolean visible);
    default RowsRange enabledIf(com.intellij.ui.layout.ComponentPredicate condition) {
        CellBase.bindCondition(this, condition, RowsRange::enabled);
        return this;
    }
    RowsRange enabled(boolean enabled);
}
