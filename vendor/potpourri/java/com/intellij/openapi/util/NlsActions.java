package com.intellij.openapi.util;

import static java.lang.annotation.ElementType.*;

import java.lang.annotation.Target;
import org.jetbrains.annotations.Nls;

public final class NlsActions {
    private NlsActions() {}

    @Target({TYPE_USE, PARAMETER, METHOD})
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "action", suffix = "description")
    public @interface ActionDescription {}

    @Target({TYPE_USE, PARAMETER, METHOD})
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "action", suffix = "text")
    public @interface ActionText {}
}
