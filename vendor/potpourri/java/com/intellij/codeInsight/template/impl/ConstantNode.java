package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.codeInsight.template.Expression;
import com.intellij.codeInsight.template.ExpressionContext;
import com.intellij.codeInsight.template.Result;
import com.intellij.codeInsight.template.TextResult;
import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

public final class ConstantNode extends Expression {
    private final Result result;
    private LookupElement[] lookupItems;
    private String advertisingText;

    public ConstantNode(String text) { this(new TextResult(text)); }
    public ConstantNode(Result result) { this.result = Objects.requireNonNull(result); }

    public ConstantNode withLookupItems(LookupElement... items) {
        lookupItems = items.clone();
        return this;
    }
    public ConstantNode withLookupItems(Collection<? extends LookupElement> items) {
        return withLookupItems(items.toArray(LookupElement[]::new));
    }
    public ConstantNode withLookupStrings(String... items) { return withLookupStrings(Arrays.asList(items)); }
    public ConstantNode withLookupStrings(Collection<String> items) {
        return withLookupItems(items.stream().map(LookupElementBuilder::create).toArray(LookupElement[]::new));
    }
    public ConstantNode withPopupAdvertisement(String message) { advertisingText = message; return this; }
    @Override public Result calculateResult(ExpressionContext context) { return result; }
    @Override public boolean requiresCommittedPSI() { return false; }
    @Override public LookupElement[] calculateLookupItems(ExpressionContext context) {
        return lookupItems == null ? null : lookupItems.clone();
    }
    @Override public String getAdvertisingText() { return advertisingText; }
}
