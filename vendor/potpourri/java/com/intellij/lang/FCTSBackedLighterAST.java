package com.intellij.lang;

import com.intellij.openapi.util.Ref;
import com.intellij.util.CharTable;
import com.intellij.util.diff.FlyweightCapableTreeStructure;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class FCTSBackedLighterAST extends LighterAST {
    private final FlyweightCapableTreeStructure<LighterASTNode> structure;

    public FCTSBackedLighterAST(CharTable table, FlyweightCapableTreeStructure<LighterASTNode> structure) {
        super(table);
        this.structure = Objects.requireNonNull(structure);
    }

    @Override public LighterASTNode getRoot() { return structure.getRoot(); }
    @Override public LighterASTNode getParent(LighterASTNode node) { return structure.getParent(node); }
    @Override public List<LighterASTNode> getChildren(LighterASTNode node) {
        Ref<LighterASTNode[]> into = Ref.create();
        int count = structure.getChildren(node, into);
        var array = into.get();
        if (count < 0 || count > 65_536 || (array == null ? count > 0 : count > array.length)) {
            throw new IllegalStateException("Invalid flyweight child count");
        }
        if (array == null) return List.of();
        try {
            return List.copyOf(Arrays.asList(array).subList(0, count));
        } finally {
            structure.disposeChildren(array, count);
        }
    }
}
