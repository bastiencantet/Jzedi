package com.intellij.lang.folding;

import com.intellij.lang.LanguageExtension;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.psi.PsiElement;
import com.intellij.util.KeyedLazyInstance;
import java.util.ArrayList;

public final class LanguageFolding extends LanguageExtension<FoldingBuilder> {
    public static final ExtensionPointName<KeyedLazyInstance<FoldingBuilder>> EP_NAME =
            ExtensionPointName.create("com.intellij.lang.foldingBuilder");
    public static final LanguageFolding INSTANCE = new LanguageFolding();
    private LanguageFolding() { super("com.intellij.lang.foldingBuilder"); }

    public static FoldingDescriptor[] buildFoldingDescriptors(FoldingBuilder builder, PsiElement root,
                                                               Document document, boolean quick) {
        if (builder == null || !root.isValid()) return FoldingDescriptor.EMPTY_ARRAY;
        var regions = builder instanceof FoldingBuilderEx advanced ? advanced.buildFoldRegions(root, document, quick)
                : builder.buildFoldRegions(root.getNode(), document);
        var accepted = new ArrayList<FoldingDescriptor>();
        for (var region : regions) {
            var range = region.getRange();
            if (range.getStartOffset() < 0 || range.getLength() == 0 || range.getEndOffset() > document.getTextLength())
                continue;
            if (region.getPlaceholderText() == null) {
                String text = builder instanceof FoldingBuilderEx advanced
                        ? advanced.getPlaceholderText(region.getElement(), range) : builder.getPlaceholderText(region.getElement());
                region.setPlaceholderText(text);
            }
            accepted.add(region);
        }
        return accepted.toArray(FoldingDescriptor[]::new);
    }
}
