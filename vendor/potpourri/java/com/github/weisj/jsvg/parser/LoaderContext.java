package com.github.weisj.jsvg.parser;

import com.github.weisj.jsvg.parser.resources.ResourcePolicy;

/** Compile-only signature for the verified desktop runtime. */
public interface LoaderContext {
    static Builder builder() { throw new UnsupportedOperationException(); }

    interface Builder {
        Builder externalResourcePolicy(ResourcePolicy policy);
        Builder documentLimits(DocumentLimits limits);
        LoaderContext build();
    }
}
