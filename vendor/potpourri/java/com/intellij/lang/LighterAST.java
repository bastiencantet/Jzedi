package com.intellij.lang;

import com.intellij.util.CharTable;

import java.util.List;
import java.util.Objects;

public abstract class LighterAST {
    private final CharTable charTable;

    public LighterAST(CharTable charTable) { this.charTable = Objects.requireNonNull(charTable); }

    public CharTable getCharTable() { return charTable; }
    public abstract LighterASTNode getRoot();
    public abstract LighterASTNode getParent(LighterASTNode node);
    public abstract List<LighterASTNode> getChildren(LighterASTNode node);
}
