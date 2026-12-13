package com.intellij.xdebugger;

import com.intellij.openapi.editor.Editor;
import com.intellij.xdebugger.impl.evaluate.ValueLookupManagerController;

/** Editor preferences shared with debugger UI. No debug process is started by this service. */
public abstract class XDebuggerUtil {
    private static final XDebuggerUtil INSTANCE = new XDebuggerUtil() {
        @Override public void disableValueLookup(Editor editor) {
            editor.putUserData(ValueLookupManagerController.DISABLE_VALUE_LOOKUP, Boolean.TRUE);
        }
    };

    public static XDebuggerUtil getInstance() { return INSTANCE; }
    public abstract void disableValueLookup(Editor editor);
}
