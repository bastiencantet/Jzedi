package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.vfs.VirtualFile;

public interface OrderEntry extends Synthetic, Comparable<OrderEntry> {
    OrderEntry[] EMPTY_ARRAY = new OrderEntry[0];
    VirtualFile[] getFiles(OrderRootType type);
    String getPresentableName();
    boolean isValid();
    Module getOwnerModule();
    <R> R accept(RootPolicy<R> policy, R initial);
    @Override default int compareTo(OrderEntry other) {
        return getPresentableName().compareTo(other.getPresentableName());
    }
}
