package com.intellij.psi.impl.source.tree;

import com.intellij.lang.FCTSBackedLighterAST;
import com.intellij.lang.FileASTNode;
import com.intellij.lang.LighterAST;
import com.intellij.lang.TreeBackedLighterAST;
import com.intellij.psi.impl.source.CharTableImpl;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.ILightStubFileElementType;
import com.intellij.util.CharTable;
import java.util.Objects;

public class FileElement extends LazyParseableElement implements FileASTNode {
    private volatile CharTable table = new CharTableImpl();

    public FileElement(IElementType type, CharSequence text) { super(type, text); }

    @Override public CharTable getCharTable() { return table; }

    public void setCharTable(CharTable table) { this.table = Objects.requireNonNull(table); }

    @Override public synchronized LighterAST getLighterAST() {
        if (!isParsed() && getElementType() instanceof ILightStubFileElementType<?> light) {
            var tree = parseWithLivePsi(() -> light.parseContentsLight(this));
            return new FCTSBackedLighterAST(getCharTable(), tree);
        }
        return new TreeBackedLighterAST(this);
    }
}
