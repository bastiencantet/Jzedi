package com.intellij.lexer;

public record LexerPositionImpl(int getOffset, int getState) implements LexerPosition {}
