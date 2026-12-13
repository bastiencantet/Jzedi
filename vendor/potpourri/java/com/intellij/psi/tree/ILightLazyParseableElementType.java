package com.intellij.psi.tree;

import com.intellij.lang.LighterASTNode;
import com.intellij.lang.LighterLazyParseableNode;
import com.intellij.util.diff.FlyweightCapableTreeStructure;

@FunctionalInterface
public interface ILightLazyParseableElementType {
    FlyweightCapableTreeStructure<LighterASTNode> parseContents(LighterLazyParseableNode node);
}
