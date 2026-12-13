package com.intellij.lang;

import com.intellij.psi.PsiComment;
import com.intellij.psi.tree.IElementType;
import java.util.List;

public interface CodeDocumentationAwareCommenter extends Commenter {
    IElementType getLineCommentTokenType();

    default List<IElementType> getLineCommentTokenTypes() {
        var type = getLineCommentTokenType();
        return type == null ? List.of() : List.of(type);
    }

    IElementType getBlockCommentTokenType();
    IElementType getDocumentationCommentTokenType();
    String getDocumentationCommentPrefix();
    String getDocumentationCommentLinePrefix();
    String getDocumentationCommentSuffix();
    boolean isDocumentationComment(PsiComment comment);
}
