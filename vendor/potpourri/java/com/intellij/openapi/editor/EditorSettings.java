package com.intellij.openapi.editor;

public interface EditorSettings {
    void setShowIntentionBulb(boolean value);
    void setCaretRowShown(boolean value);
    void setBlinkCaret(boolean value);
    boolean isUseSoftWraps();
    void setUseSoftWraps(boolean value);
    boolean isCamelWords();
    void setCamelWords(boolean value);
    boolean isLineNumbersShown();
    void setLineNumbersShown(boolean value);
    boolean isWhitespacesShown();
    void setWhitespacesShown(boolean value);
    boolean isLineMarkerAreaShown();
    void setLineMarkerAreaShown(boolean value);
    boolean isIndentGuidesShown();
    void setIndentGuidesShown(boolean value);
    boolean isFoldingOutlineShown();
    void setFoldingOutlineShown(boolean value);
    boolean isRightMarginShown();
    void setRightMarginShown(boolean value);
    int getAdditionalColumnsCount();
    void setAdditionalColumnsCount(int value);
    int getAdditionalLinesCount();
    void setAdditionalLinesCount(int value);
}
