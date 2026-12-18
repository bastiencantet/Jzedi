package com.intellij.codeInsight.template;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupFocusDegree;

public abstract class Expression {
    public abstract Result calculateResult(ExpressionContext context);
    public Result calculateQuickResult(ExpressionContext context) { return calculateResult(context); }
    public abstract LookupElement[] calculateLookupItems(ExpressionContext context);
    public String getAdvertisingText() { return null; }
    public boolean requiresCommittedPSI() { return true; }
    public LookupFocusDegree getLookupFocusDegree() { return LookupFocusDegree.FOCUSED; }
}
