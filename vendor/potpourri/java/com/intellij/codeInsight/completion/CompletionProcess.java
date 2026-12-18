package com.intellij.codeInsight.completion;

@FunctionalInterface
public interface CompletionProcess {
    boolean isAutopopupCompletion();
}
