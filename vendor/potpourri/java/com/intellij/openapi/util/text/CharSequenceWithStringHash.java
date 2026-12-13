package com.intellij.openapi.util.text;

/** A sequence whose hash code equals that of a String with the same characters. */
public interface CharSequenceWithStringHash extends CharSequence {
    @Override int hashCode();
}
