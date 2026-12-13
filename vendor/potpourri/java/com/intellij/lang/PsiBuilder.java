package com.intellij.lang;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;

public interface PsiBuilder extends SyntaxTreeBuilder, UserDataHolder {
    interface Marker extends SyntaxTreeBuilder.Marker {
        @Override Marker precede();
    }

    Project getProject();
    ASTNode getTreeBuilt();
    default com.intellij.util.diff.FlyweightCapableTreeStructure<LighterASTNode> getLightTree() {
        return new TreeBackedLighterAST(getTreeBuilt());
    }
    @Override Marker mark();
}
