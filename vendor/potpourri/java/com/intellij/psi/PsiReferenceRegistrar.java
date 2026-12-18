package com.intellij.psi;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.patterns.ElementPattern;

public abstract class PsiReferenceRegistrar implements UserDataHolder {
    public static final double DEFAULT_PRIORITY = 0;
    public static final double HIGHER_PRIORITY = 100;
    public static final double LOWER_PRIORITY = -100;
    private final UserDataHolderBase data = new UserDataHolderBase();

    public void registerReferenceProvider(ElementPattern<? extends PsiElement> pattern, PsiReferenceProvider provider) {
        registerReferenceProvider(pattern, provider, DEFAULT_PRIORITY);
    }
    public abstract <T extends PsiElement> void registerReferenceProvider(ElementPattern<T> pattern,
            PsiReferenceProvider provider, double priority);
    @Override public <T> T getUserData(Key<T> key) { return data.getUserData(key); }
    @Override public <T> void putUserData(Key<T> key, T value) { data.putUserData(key, value); }
}
