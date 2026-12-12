package com.intellij.psi.tree;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import java.util.Objects;

public class IReparseableElementType extends ILazyParseableElementType implements IReparseableElementTypeBase {
    public IReparseableElementType(String name) {
        super(name);
    }

    public IReparseableElementType(String name, Language language) {
        super(name, Objects.requireNonNull(language));
    }

    public IReparseableElementType(String name, Language language, boolean register) {
        super(name, Objects.requireNonNull(language), register);
    }

    public boolean isParsable(CharSequence text, Language fileLanguage, Project project) {
        Objects.requireNonNull(text);
        Objects.requireNonNull(fileLanguage);
        Objects.requireNonNull(project);
        return false;
    }

    @Override public boolean isParsable(ASTNode parent, CharSequence text, Language fileLanguage, Project project) {
        return isParsable(Objects.requireNonNull(text), Objects.requireNonNull(fileLanguage),
                Objects.requireNonNull(project));
    }
}
