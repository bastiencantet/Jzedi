package com.intellij.spellchecker;

import com.intellij.openapi.util.io.FileUtilRt;
import java.util.Objects;

/** Java ABI for the spellchecker's dictionary file-name predicate. */
public final class SpellCheckerManagerKt {
    private SpellCheckerManagerKt() {}

    public static boolean isDic(String path) {
        Objects.requireNonNull(path, "path");
        int separator = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return FileUtilRt.extensionEquals(path, "dic") || FileUtilRt.extensionEquals(path, "txt")
                || path.lastIndexOf('.') <= separator;
    }
}
