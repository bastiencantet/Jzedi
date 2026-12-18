package com.intellij.openapi.actionSystem;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.concurrent.ConcurrentHashMap;

public final class InjectedDataKeys {
    private static final String PREFIX = "$injected$.";
    private static final ConcurrentHashMap<String, String> IDS = new ConcurrentHashMap<>();
    public static final DataKey<Editor> EDITOR = injectedKey(CommonDataKeys.EDITOR);
    public static final DataKey<Caret> CARET = injectedKey(CommonDataKeys.CARET);
    public static final DataKey<VirtualFile> VIRTUAL_FILE = injectedKey(CommonDataKeys.VIRTUAL_FILE);
    public static final DataKey<PsiFile> PSI_FILE = injectedKey(CommonDataKeys.PSI_FILE);
    public static final DataKey<PsiElement> PSI_ELEMENT = injectedKey(CommonDataKeys.PSI_ELEMENT);
    public static final DataKey<Language> LANGUAGE = injectedKey(CommonDataKeys.LANGUAGE);

    private InjectedDataKeys() {}

    public static String injectedId(String id) { return IDS.get(id); }
    public static String uninjectedId(String id) { return id.startsWith(PREFIX) ? id.substring(PREFIX.length()) : null; }

    public static <T> DataKey<T> injectedKey(DataKey<T> key) {
        return DataKey.create(IDS.computeIfAbsent(key.getName(), id -> PREFIX + id));
    }

    public static Object getInjectedData(String id, DataProvider provider) {
        String injected = injectedId(id);
        Object value = injected == null ? null : provider.getData(injected);
        return value == null || value == CustomizedDataContext.EXPLICIT_NULL ? provider.getData(id) : value;
    }
}
