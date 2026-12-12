package com.intellij.psi.tree;

import com.intellij.lang.Language;
import com.intellij.psi.stubs.PsiFileStub;
import com.intellij.psi.stubs.StubSerializer;

public abstract class StubFileElementType<T extends PsiFileStub<?>> extends IFileElementType
        implements StubSerializer<T> {
    public static final String DEFAULT_EXTERNAL_ID = "psi.file";

    public StubFileElementType(Language language) { super(language); }
    public StubFileElementType(String name, Language language) { super(name, language); }
}
