package com.intellij.lang;

import com.intellij.util.CharTable;

public interface FileASTNode extends ASTNode {
    CharTable getCharTable();
    boolean isParsed();
    LighterAST getLighterAST();
}
