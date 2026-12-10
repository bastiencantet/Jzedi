package com.intellij.openapi.actionSystem.impl;

import com.intellij.platform.ide.progress.TasksKt;
import com.intellij.ui.awt.RelativePoint;
import java.awt.Component;
import java.awt.Cursor;
import javax.swing.SwingUtilities;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function1;

public final class Utils {
    public static final Utils INSTANCE = new Utils();
    private Utils() {}

    public Object computeWithProgressIcon(RelativePoint anchor, Component component, String place,
                                          Function1<? super Continuation<Object>, ?> action) throws Throwable {
        Component target = component != null ? component : anchor == null ? null : anchor.getComponent();
        boolean showProgress = target != null && SwingUtilities.isEventDispatchThread();
        Cursor cursor = showProgress && target.isCursorSet() ? target.getCursor() : null;
        if (showProgress) target.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            return TasksKt.runWithModalProgressBlocking(null, place, (scope, continuation) -> action.invoke(continuation));
        } finally {
            if (showProgress) target.setCursor(cursor);
        }
    }
}
