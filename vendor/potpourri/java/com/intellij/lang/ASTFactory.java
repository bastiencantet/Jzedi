package com.intellij.lang;

import com.intellij.psi.impl.source.tree.CompositeElement;
import com.intellij.psi.impl.source.tree.LeafElement;
import com.intellij.psi.impl.source.tree.TreeElement;
import com.intellij.psi.tree.IElementType;
import java.util.IdentityHashMap;

/** Optional language-specific syntax nodes, scoped to the plugin owning the current parse. */
public abstract class ASTFactory {
    private static final LanguageExtension<ASTFactory> FACTORIES =
            new LanguageExtension<>("lang.ast.factory", ASTFactory.class);

    public CompositeElement createComposite(IElementType type) { return null; }
    public LeafElement createLeaf(IElementType type, CharSequence text) { return null; }

    /** Do not cache extension objects globally. A source may span several token languages. */
    static final class Registry {
        private final IdentityHashMap<Language, ASTFactory> factories = new IdentityHashMap<>();

        private synchronized ASTFactory lookup(Language language) {
            if (language == null || language == Language.ANY) return null;
            if (!factories.containsKey(language)) factories.put(language, FACTORIES.forLanguage(language));
            return factories.get(language);
        }

        TreeElement create(ASTNode original, boolean leaf) {
            var type = original.getElementType();
            var factory = lookup(type.getLanguage());
            if (factory == null) return null;
            var custom = leaf ? factory.createLeaf(type, original.getChars()) : factory.createComposite(type);
            if (custom == null) return null;
            if (custom.getElementType() != type || custom.getNode() != custom
                    || leaf && !original.getText().equals(custom.getText())) {
                throw new IllegalStateException("The language factory changed the syntax type or leaf text");
            }
            custom.attachToParse(new Binding(original));
            return custom;
        }
    }

    /** Only the builder can create an attachment to a parsed node. */
    public static final class Binding {
        private final ASTNode node;
        private Binding(ASTNode node) { this.node = node; }
        public ASTNode node() { return node; }
    }
}
