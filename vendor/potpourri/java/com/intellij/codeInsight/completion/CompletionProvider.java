package com.intellij.codeInsight.completion;

import com.intellij.util.ProcessingContext;

public abstract class CompletionProvider<V extends CompletionParameters> {
    protected CompletionProvider() {}

    protected abstract void addCompletions(V parameters, ProcessingContext context, CompletionResultSet result);

    public final void addCompletionVariants(V parameters, ProcessingContext context, CompletionResultSet result) {
        addCompletions(parameters, context, result);
    }
}
