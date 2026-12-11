package com.intellij.openapi.editor.impl;

public final class PreviewSettings implements com.intellij.openapi.editor.EditorSettings {
    private final java.util.function.Consumer<Boolean> lineWrap;
    private final java.util.function.Consumer<Boolean> blink;
    private boolean softWraps;
    private boolean showIntentionBulb = true;
    private boolean caretRowShown = true;

    @Override public void setShowIntentionBulb(boolean value) { showIntentionBulb = value; }
    public boolean isShowIntentionBulb() { return showIntentionBulb; }
    @Override public void setCaretRowShown(boolean value) { caretRowShown = value; }
    public boolean isCaretRowShown() { return caretRowShown; }
    @Override public void setBlinkCaret(boolean value) { blink.accept(value); }

    public PreviewSettings() { this(value -> {}, value -> {}); }

    PreviewSettings(java.util.function.Consumer<Boolean> lineWrap, java.util.function.Consumer<Boolean> blink) {
        this.lineWrap = lineWrap;
        this.blink = blink;
    }
    public boolean isUseSoftWraps() { return softWraps; }
    public void setUseSoftWraps(boolean value) {
        softWraps = value;
        lineWrap.accept(value);
    }

    private boolean camelWords;
    public boolean isCamelWords() { return camelWords; }
    public void setCamelWords(boolean value) { camelWords = value; }
    private boolean lineNumbersShown;
    public boolean isLineNumbersShown() { return lineNumbersShown; }
    public void setLineNumbersShown(boolean value) { lineNumbersShown = value; }
    private boolean whitespacesShown;
    public boolean isWhitespacesShown() { return whitespacesShown; }
    public void setWhitespacesShown(boolean value) { whitespacesShown = value; }
    private boolean lineMarkerAreaShown;
    public boolean isLineMarkerAreaShown() { return lineMarkerAreaShown; }
    public void setLineMarkerAreaShown(boolean value) { lineMarkerAreaShown = value; }
    private boolean indentGuidesShown;
    public boolean isIndentGuidesShown() { return indentGuidesShown; }
    public void setIndentGuidesShown(boolean value) { indentGuidesShown = value; }
    private boolean foldingOutlineShown;
    public boolean isFoldingOutlineShown() { return foldingOutlineShown; }
    public void setFoldingOutlineShown(boolean value) { foldingOutlineShown = value; }
    private boolean rightMarginShown;
    public boolean isRightMarginShown() { return rightMarginShown; }
    public void setRightMarginShown(boolean value) { rightMarginShown = value; }
    private int additionalColumnsCount;
    public int getAdditionalColumnsCount() { return additionalColumnsCount; }
    public void setAdditionalColumnsCount(int value) { additionalColumnsCount = value; }
    private int additionalLinesCount;
    public int getAdditionalLinesCount() { return additionalLinesCount; }
    public void setAdditionalLinesCount(int value) { additionalLinesCount = value; }
}
