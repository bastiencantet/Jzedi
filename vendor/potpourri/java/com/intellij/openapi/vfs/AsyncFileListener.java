package com.intellij.openapi.vfs;

import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import java.util.List;

public interface AsyncFileListener {
    ChangeApplier prepareChange(List<? extends VFileEvent> events);

    interface ChangeApplier {
        default void beforeVfsChange() {}
        default void afterVfsChange() {}
    }
}
