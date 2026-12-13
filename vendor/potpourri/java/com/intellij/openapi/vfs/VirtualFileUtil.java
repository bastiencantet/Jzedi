package com.intellij.openapi.vfs;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Key;
import com.intellij.testFramework.LightVirtualFileBase;
import java.io.IOException;
import java.util.Objects;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;

public final class VirtualFileUtil {
    private VirtualFileUtil() {}

    public static VirtualFile originalFileOrSelf(VirtualFile file) {
        if (file instanceof LightVirtualFileBase copy && copy.getOriginalFile() != null)
            return copy.getOriginalFile();
        return file;
    }

    public static boolean isFile(VirtualFile file) {
        return file.isValid() && !file.isDirectory();
    }

    public static String readText(VirtualFile file) throws IOException {
        return VfsUtilCore.loadText(file);
    }

    public static <T> T getCachedValue(VirtualFile file, Key<VirtualFileCachedValue<T>> key, boolean soft,
            Function1<? super VirtualFile, Boolean> cacheIf,
            Function2<? super VirtualFile, ? super CharSequence, ? extends T> compute) {
        Objects.requireNonNull(file);
        Objects.requireNonNull(key);
        Objects.requireNonNull(compute);
        ProgressManager.checkCanceled();
        if (!file.isValid()) return compute.invoke(file, null);
        FileDocumentManager manager = FileDocumentManager.getInstance();
        Document document = manager.getCachedDocument(file);
        long fileStamp = file.getModificationStamp();
        long documentStamp;
        try {
            documentStamp = document == null ? -1 : document.getModificationStamp();
        } catch (UnsupportedOperationException unavailable) {
            return compute.invoke(file, document.getImmutableCharSequence());
        }
        var previous = file.getUserData(key);
        if (previous != null && previous.matches(fileStamp, documentStamp, document)) {
            T hit = previous.getData$intellij_platform_core();
            if (hit != null) return hit;
        }
        CharSequence text;
        try {
            text = document == null ? VfsUtilCore.loadText(file) : document.getImmutableCharSequence();
        } catch (IOException unavailable) {
            return compute.invoke(file, null);
        }
        T result = compute.invoke(file, text);
        ProgressManager.checkCanceled();
        // Another editor or a callback may have changed the snapshot during computation.
        if (result != null && (cacheIf == null || cacheIf.invoke(file))
                && file.isValid() && fileStamp == file.getModificationStamp()
                && manager.getCachedDocument(file) == document
                && (document == null || documentStamp == document.getModificationStamp())) {
            file.replace(key, previous, new VirtualFileCachedValue<>(
                    result, soft, fileStamp, documentStamp, document));
        }
        return result;
    }

    public static <T> T getCachedValue$default(VirtualFile file, Key<VirtualFileCachedValue<T>> key, boolean soft,
            Function1<? super VirtualFile, Boolean> cacheIf,
            Function2<? super VirtualFile, ? super CharSequence, ? extends T> compute, int defaults, Object unused) {
        return getCachedValue(file, key, (defaults & 2) == 0 && soft,
                (defaults & 4) == 0 ? cacheIf : null, compute);
    }
}
