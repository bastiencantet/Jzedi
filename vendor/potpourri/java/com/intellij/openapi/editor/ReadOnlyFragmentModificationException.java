package com.intellij.openapi.editor;

import com.intellij.openapi.editor.event.DocumentEvent;

public class ReadOnlyFragmentModificationException extends RuntimeException {
    public static final String MESSAGE = "The document edit intersects a guarded block";

    private final DocumentEvent event;
    private final RangeMarker guard;

    public ReadOnlyFragmentModificationException(DocumentEvent event, RangeMarker guard) {
        super(MESSAGE);
        this.event = event;
        this.guard = guard;
    }

    public DocumentEvent getIllegalAttemptEvent() { return event; }
    public RangeMarker getGuardedBlock() { return guard; }
}
