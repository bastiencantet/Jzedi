package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import java.util.Objects;

public interface IReparseableElementTypeBase extends ILazyParseableElementTypeBase {
    default boolean isParsable(ASTNode parent, CharSequence text, Language fileLanguage, Project project) {
        Objects.requireNonNull(text);
        Objects.requireNonNull(fileLanguage);
        Objects.requireNonNull(project);
        return false;
    }

    default boolean isReparseable(ASTNode current, CharSequence text, Language fileLanguage, Project project) {
        return isParsable(Objects.requireNonNull(current).getTreeParent(), Objects.requireNonNull(text),
                Objects.requireNonNull(fileLanguage), Objects.requireNonNull(project));
    }

    /** Allows an implementation to reject two already-parsed nodes. */
    default boolean isValidReparse(ASTNode oldNode, ASTNode newNode) {
        Objects.requireNonNull(oldNode);
        Objects.requireNonNull(newNode);
        return true;
    }
}
