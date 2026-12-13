package com.intellij.util.io;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class DigestUtil {
    private DigestUtil() {}

    public static MessageDigest md5() {
        try {
            return MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("The Java runtime does not provide MD5", failure);
        }
    }
}
