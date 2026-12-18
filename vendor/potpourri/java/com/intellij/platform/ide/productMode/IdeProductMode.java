package com.intellij.platform.ide.productMode;

import com.intellij.platform.runtime.product.ProductMode;

public interface IdeProductMode {
    Companion Companion = new Companion();
    ProductMode getCurrentMode();

    static IdeProductMode getInstance() { return Companion.getInstance(); }
    static boolean isBackend() { return Companion.isBackend(); }
    static boolean isFrontend() { return Companion.isFrontend(); }
    static boolean isMonolith() { return Companion.isMonolith(); }

    final class Companion {
        // A window worker runs local providers. It is not a split IntelliJ frontend or backend.
        private final IdeProductMode local = () -> ProductMode.MONOLITH;

        private Companion() {}
        public IdeProductMode getInstance() { return local; }
        public boolean isBackend() { return getInstance().getCurrentMode() == ProductMode.BACKEND; }
        public boolean isFrontend() { return getInstance().getCurrentMode() == ProductMode.FRONTEND; }
        public boolean isMonolith() { return getInstance().getCurrentMode() == ProductMode.MONOLITH; }
    }
}
