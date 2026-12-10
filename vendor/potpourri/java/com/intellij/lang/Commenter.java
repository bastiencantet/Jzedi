package com.intellij.lang;

public interface Commenter {
    String getLineCommentPrefix();
    String getBlockCommentPrefix();
    String getBlockCommentSuffix();
    default String getCommentedBlockCommentPrefix() { return null; }
    default String getCommentedBlockCommentSuffix() { return null; }
}
