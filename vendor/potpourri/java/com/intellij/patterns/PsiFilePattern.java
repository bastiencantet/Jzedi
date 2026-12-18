package com.intellij.patterns;

import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import java.util.function.Predicate;

public class PsiFilePattern<T extends PsiFile, Self extends PsiFilePattern<T, Self>> extends PsiElementPattern<T, Self> {
    protected PsiFilePattern(InitialPatternCondition<T> condition) { super(condition); }
    protected PsiFilePattern(Class<T> type) { super(type); }

    public Self withOriginalFile(ElementPattern<? extends T> pattern) {
        return where("withOriginalFile", (file, context) -> pattern.accepts(file.getOriginalFile(), context));
    }

    public Self withVirtualFile(ElementPattern<? extends VirtualFile> pattern) {
        return where("withVirtualFile", (file, context) -> pattern.accepts(file.getVirtualFile(), context));
    }

    public Self withFileType(ElementPattern<? extends FileType> pattern) {
        return where("withFileType", (file, context) -> pattern.accepts(file.getFileType(), context));
    }

    public Self withLanguage(Predicate<Language> predicate) {
        return where("withLanguage", (file, context) -> predicate.test(file.getLanguage()));
    }

    public static class Capture<T extends PsiFile> extends PsiFilePattern<T, Capture<T>> {
        protected Capture(Class<T> type) { super(type); }
        public Capture(InitialPatternCondition<T> condition) { super(condition); }
    }
}
