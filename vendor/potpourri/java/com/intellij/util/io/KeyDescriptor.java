package com.intellij.util.io;

import com.intellij.util.containers.hash.EqualityPolicy;

public interface KeyDescriptor<T> extends EqualityPolicy<T>, DataExternalizer<T> {}
