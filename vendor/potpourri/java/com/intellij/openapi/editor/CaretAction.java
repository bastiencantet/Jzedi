package com.intellij.openapi.editor;

@FunctionalInterface
public interface CaretAction { void perform(Caret caret); }
