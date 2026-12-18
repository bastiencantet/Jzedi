package com.intellij.ui.dsl.builder;

import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import com.intellij.ui.dsl.gridLayout.UnscaledGapsKt;

public interface SpacingConfiguration {
    int getHorizontalSmallGap();
    int getHorizontalDefaultGap();
    int getHorizontalColumnsGap();
    int getHorizontalCommentGap();
    int getHorizontalIndent();
    int getHorizontalToggleButtonIndent();
    int getVerticalComponentGap();
    int getVerticalCommentBottomGap();
    int getVerticalSmallGap();
    int getVerticalMediumGap();
    int getButtonGroupHeaderBottomGap();
    int getSegmentedButtonVerticalGap();
    int getSegmentedButtonHorizontalGap();
    default UnscaledGaps getDialogUnscaledGaps() { return UnscaledGapsKt.UnscaledGaps(10, 12, 10, 12); }
}
