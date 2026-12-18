package com.intellij.openapi.roots;

public class RootPolicy<R> {
    public R visitOrderEntry(OrderEntry entry, R value) { return value; }
    public R visitModuleSourceOrderEntry(ModuleSourceOrderEntry entry, R value) { return visitOrderEntry(entry, value); }
    public R visitModuleOrderEntry(ModuleOrderEntry entry, R value) { return visitOrderEntry(entry, value); }
    public R visitLibraryOrderEntry(LibraryOrderEntry entry, R value) { return visitOrderEntry(entry, value); }
    public R visitJdkOrderEntry(JdkOrderEntry entry, R value) { return visitOrderEntry(entry, value); }
}
