package com.github.weisj.jsvg.parser;

import com.github.weisj.jsvg.SVGDocument;
import java.net.URI;

/** Compile-only signature for the verified desktop runtime. */
public final class SVGLoader {
    public native SVGDocument load(XMLInput source, URI base, LoaderContext context);
}
