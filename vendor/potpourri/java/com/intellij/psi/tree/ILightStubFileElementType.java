package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.lang.LightPsiParser;
import com.intellij.lang.LighterASTNode;
import com.intellij.lang.PsiBuilderFactory;
import com.intellij.psi.stubs.LightStubBuilder;
import com.intellij.psi.stubs.PsiFileStub;
import com.intellij.util.diff.FlyweightCapableTreeStructure;

public class ILightStubFileElementType<T extends PsiFileStub<?>> extends IStubFileElementType<T> {
    public ILightStubFileElementType(Language language) { super(language); }
    public ILightStubFileElementType(String name, Language language) { super(name, language); }

    @Override public LightStubBuilder getBuilder() { return new LightStubBuilder(); }

    public FlyweightCapableTreeStructure<LighterASTNode> parseContentsLight(ASTNode chameleon) {
        var project = chameleon.getPsi().getProject();
        var language = getLanguage();
        var definition = LanguageParserDefinitions.INSTANCE.forLanguage(language);
        if (definition == null) throw new UnsupportedOperationException("No parser for " + language.getID());
        var builder = PsiBuilderFactory.getInstance().createBuilder(project, chameleon);
        var parser = definition.createParser(project);
        if (parser instanceof LightPsiParser light) light.parseLight(this, builder);
        else parser.parse(this, builder);
        var tree = builder.getLightTree();
        if (tree.getRoot().getTokenType() != this) {
            throw new IllegalStateException("The lightweight parser returned a different root");
        }
        return tree;
    }
}
