package com.intellij.lang.folding;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.FoldingGroup;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import java.util.Objects;
import java.util.Set;

public class FoldingDescriptor {
    public static final FoldingDescriptor[] EMPTY_ARRAY = new FoldingDescriptor[0];
    public static final FoldingDescriptor[] EMPTY = EMPTY_ARRAY;
    private final ASTNode node;
    private final TextRange range;
    private final FoldingGroup group;
    private final Set<Object> dependencies;
    private final Boolean collapsed;
    private final boolean fixed;
    private String placeholder;
    private boolean removable;
    private boolean gutter;

    public FoldingDescriptor(ASTNode node, TextRange range) { this(node, range, null); }
    public FoldingDescriptor(PsiElement element, TextRange range) { this(element.getNode(), range); }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group) { this(node, range, group, Set.of()); }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group, Set<Object> dependencies) {
        this(node, range, group, dependencies, false);
    }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group, Set<Object> dependencies, boolean fixed) {
        this(node, range, group, dependencies, fixed, null, null);
    }
    public FoldingDescriptor(PsiElement element, int start, int end, FoldingGroup group, String text) {
        this(element.getNode(), new TextRange(start, end), group, text);
    }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group, String text) {
        this(node, range, group, text, null, Set.of());
    }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group, String text, Boolean collapsed,
                             Set<Object> dependencies) {
        this(node, range, group, dependencies, false, text, collapsed);
    }
    public FoldingDescriptor(ASTNode node, TextRange range, FoldingGroup group, Set<Object> dependencies, boolean fixed,
                             String text, Boolean collapsed) {
        this.node = Objects.requireNonNull(node);
        this.range = Objects.requireNonNull(range);
        this.group = group;
        this.dependencies = Set.copyOf(dependencies);
        this.fixed = fixed;
        this.placeholder = text;
        this.collapsed = collapsed;
    }
    public ASTNode getElement() { return node; }
    public TextRange getRange() { return range; }
    public FoldingGroup getGroup() { return group; }
    public String getPlaceholderText() { return placeholder; }
    public void setPlaceholderText(String value) { placeholder = value; }
    public Set<Object> getDependencies() { return dependencies; }
    public boolean isNonExpandable() { return fixed; }
    public Boolean isCollapsedByDefault() { return collapsed; }
    public boolean canBeRemovedWhenCollapsed() { return removable; }
    public void setCanBeRemovedWhenCollapsed(boolean value) { removable = value; }
    public boolean isGutterMarkEnabledForSingleLine() { return gutter; }
    public void setGutterMarkEnabledForSingleLine(boolean value) { gutter = value; }
    @Override public String toString() { return range + " " + placeholder; }
}
