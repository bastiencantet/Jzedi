package com.intellij.codeInsight.lookup;

import java.util.Objects;

public abstract class LookupElementWeigher {
    private final String id;
    private final boolean negated;
    private final boolean prefixDependent;

    protected LookupElementWeigher(String id) { this(id, false, false); }

    protected LookupElementWeigher(String id, boolean negated, boolean prefixDependent) {
        this.id = Objects.requireNonNull(id);
        this.negated = negated;
        this.prefixDependent = prefixDependent;
    }

    public boolean isNegated() { return negated; }
    public boolean isPrefixDependent() { return prefixDependent; }
    @Override public String toString() { return id; }

    public Comparable<?> weigh(LookupElement element, WeighingContext context) { return weigh(element); }
    public Comparable<?> weigh(LookupElement element) {
        throw new UnsupportedOperationException("The completion weigher must supply a weight");
    }
}
