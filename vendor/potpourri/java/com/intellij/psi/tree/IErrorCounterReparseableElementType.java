package com.intellij.psi.tree;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;

/** A region can be reparsed in place only when the plugin reports a clean boundary. */
public abstract class IErrorCounterReparseableElementType extends IReparseableElementType {
    public static final int NO_ERRORS = 0;
    public static final int FATAL_ERROR = Integer.MIN_VALUE;

    public IErrorCounterReparseableElementType(String name, Language language) {
        super(name, language);
    }

    public abstract int getErrorsCount(CharSequence text, Language fileLanguage, Project project);

    @Override public boolean isParsable(CharSequence text, Language fileLanguage, Project project) {
        if (text == null || fileLanguage == null || project == null) {
            throw new IllegalArgumentException("Text, file language and project are required");
        }
        return getErrorsCount(text, fileLanguage, project) == NO_ERRORS;
    }
}
