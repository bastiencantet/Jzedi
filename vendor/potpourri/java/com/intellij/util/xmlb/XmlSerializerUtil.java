package com.intellij.util.xmlb;

public final class XmlSerializerUtil {
    private XmlSerializerUtil() {}
    public static <T> void copyBean(T source, T target) {
        XmlSerializer.deserializeInto(target, XmlSerializer.serialize(source));
    }
}
