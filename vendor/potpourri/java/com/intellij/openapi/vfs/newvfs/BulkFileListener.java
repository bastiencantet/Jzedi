package com.intellij.openapi.vfs.newvfs;

import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import java.util.List;

public interface BulkFileListener {
    default void before(List<? extends VFileEvent> events) {}
    default void after(List<? extends VFileEvent> events) {}
}
