package com.intellij.psi.stubs;

import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.ParameterizedCachedValueProvider;
import java.util.Objects;

/** Provides the regular PSI cache path for plugins that also support stub building. */
public final class StubBuildCachedValuesManager {
    private StubBuildCachedValuesManager() {}

    public static final class StubBuildCachedValueProvider<T, E extends PsiElement> {
        private final Key<CachedValue<T>> key;
        private final ParameterizedCachedValueProvider<T, E> provider;

        public StubBuildCachedValueProvider(String name, ParameterizedCachedValueProvider<T, E> provider) {
            this.key = Key.create(Objects.requireNonNull(name));
            this.provider = Objects.requireNonNull(provider);
        }
    }

    public static <T, E extends PsiElement> T getCachedValueStubBuildOptimized(
            E element, StubBuildCachedValueProvider<T, E> provider) {
        Objects.requireNonNull(provider);
        return CachedValuesManager.getCachedValue(element, provider.key, () -> provider.provider.compute(element));
    }
}
