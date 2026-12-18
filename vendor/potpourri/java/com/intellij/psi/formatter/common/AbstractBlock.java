package com.intellij.psi.formatter.common;

import com.intellij.formatting.*;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import java.util.List;

public abstract class AbstractBlock implements ASTBlock, ExtraRangesProvider {
    public static final List<Block> EMPTY = List.of();
    protected final ASTNode myNode;
    protected final Wrap myWrap;
    protected final Alignment myAlignment;
    private List<Block> children;
    private boolean indents;
    protected AbstractBlock(ASTNode node, Wrap wrap, Alignment alignment) {
        myNode = node;
        myWrap = wrap;
        myAlignment = alignment;
    }
    @Override public TextRange getTextRange() { return myNode.getTextRange(); }
    @Override public List<Block> getSubBlocks() {
        if (children == null) children = List.copyOf(buildChildren());
        return children;
    }
    public void setBuildIndentsOnly(boolean value) {
        if (indents != value) children = null;
        indents = value;
    }
    protected boolean isBuildIndentsOnly() { return indents; }
    protected abstract List<Block> buildChildren();
    @Override public Wrap getWrap() { return myWrap; }
    @Override public Indent getIndent() { return null; }
    @Override public Alignment getAlignment() { return myAlignment; }
    @Override public ASTNode getNode() { return myNode; }
    protected Indent getChildIndent() { return null; }
    @Override public ChildAttributes getChildAttributes(int index) { return new ChildAttributes(getChildIndent(), null); }
    @Override public boolean isIncomplete() { return false; }
    @Override public List<TextRange> getExtraRangesToFormat(FormattingRangesInfo info) { return List.of(); }
    @Override public String toString() { return myNode.getElementType() + " " + getTextRange(); }
}
