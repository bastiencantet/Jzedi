package com.intellij.lang.xml;

import com.intellij.lang.CompositeLanguage;
import com.intellij.lang.Language;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class XMLLanguage extends CompositeLanguage {
    public static final Companion Companion = new Companion(null);
    public static final XMLLanguage INSTANCE = new XMLLanguage(null, "XML", "text/xml", "application/xml");

    protected XMLLanguage(Language base, String id, String... mimeTypes) { super(base, id, mimeTypes); }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
    }
}
