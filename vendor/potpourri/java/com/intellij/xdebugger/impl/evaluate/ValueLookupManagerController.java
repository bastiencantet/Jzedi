package com.intellij.xdebugger.impl.evaluate;

import com.intellij.openapi.util.Key;

public final class ValueLookupManagerController {
    public static final Key<Boolean> DISABLE_VALUE_LOOKUP = Key.create("DISABLE_VALUE_LOOKUP");
    private ValueLookupManagerController() {}
}
