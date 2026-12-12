package com.intellij.extapi.psi;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.lang.ParserDefinition;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.impl.source.PsiFileImpl;
import java.util.Objects;

public abstract class PsiFileBase extends PsiFileImpl {
    private final Language language;
    private final ParserDefinition definition;

    protected PsiFileBase(FileViewProvider provider, Language language) {
        super(provider);
        this.language = participatingLanguage(provider, Objects.requireNonNull(language));
        definition = LanguageParserDefinitions.INSTANCE.forLanguage(this.language);
        if (definition == null) throw new IllegalStateException("No declared parser for " + this.language.getID());
        var root = definition.getFileNodeType();
        if (!this.language.isKindOf(root.getLanguage())) {
            throw new IllegalStateException("Parser returned an unrelated root language");
        }
        init(root, root);
    }

    private static Language participatingLanguage(FileViewProvider provider, Language requested) {
        var supported = provider.getLanguages();
        if (supported.contains(requested)) return requested;
        for (var candidate : supported) if (candidate.isKindOf(requested)) return candidate;
        throw new IllegalArgumentException("Language does not participate in this view: " + requested.getID());
    }

    @Override public final Language getLanguage() { return language; }
    @Override public void accept(PsiElementVisitor visitor) { visitor.visitFile(this); }
    public ParserDefinition getParserDefinition() { return definition; }
}
