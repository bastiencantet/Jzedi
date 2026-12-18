package com.intellij.ui.dsl.builder;

import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import com.intellij.ui.dsl.gridLayout.UnscaledGapsKt;

public class IntelliJSpacingConfiguration implements SpacingConfiguration {
    private final int indent;
    private final UnscaledGaps dialog = UnscaledGapsKt.UnscaledGaps(10, 12, 10, 12);

    public IntelliJSpacingConfiguration() {
        var icon = javax.swing.UIManager.getIcon("CheckBox.icon");
        indent = icon == null ? 18 : icon.getIconWidth() + 5;
    }

    @Override public int getHorizontalSmallGap() { return 6; }
    @Override public int getHorizontalDefaultGap() { return 16; }
    @Override public int getHorizontalColumnsGap() { return 60; }
    @Override public int getHorizontalCommentGap() { return 12; }
    @Override public int getHorizontalIndent() { return indent; }
    @Override public int getHorizontalToggleButtonIndent() { return indent; }
    @Override public int getVerticalComponentGap() { return 6; }
    @Override public int getVerticalCommentBottomGap() { return 2; }
    @Override public int getVerticalSmallGap() { return 8; }
    @Override public int getVerticalMediumGap() { return 20; }
    @Override public int getButtonGroupHeaderBottomGap() { return 2; }
    @Override public int getSegmentedButtonVerticalGap() { return 3; }
    @Override public int getSegmentedButtonHorizontalGap() { return 12; }
    @Override public UnscaledGaps getDialogUnscaledGaps() { return dialog; }
}
