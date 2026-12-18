package com.intellij.openapi.roots;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;

public interface ModuleFileIndex extends FileIndex {
    default OrderEntry getOrderEntryForFile(VirtualFile file) {
        var entries = getOrderEntriesForFile(file);
        return entries.isEmpty() ? null : entries.get(0);
    }
    List<OrderEntry> getOrderEntriesForFile(VirtualFile file);
}
