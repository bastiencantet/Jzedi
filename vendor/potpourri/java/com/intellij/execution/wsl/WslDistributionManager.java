package com.intellij.execution.wsl;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** WSL only exists on Windows. The bridge runs on macOS and Linux, where the platform also reports no distribution. */
public class WslDistributionManager implements Disposable {
    public static WslDistributionManager getInstance() {
        return ApplicationManager.getApplication().getService(WslDistributionManager.class);
    }

    public List<?> getInstalledDistributions() { return List.of(); }
    public List<?> getCachedInstalledDistributions() { return List.of(); }
    public List<?> getLastInstalledDistributions() { return List.of(); }
    public CompletableFuture<List<?>> getInstalledDistributionsFuture() { return CompletableFuture.completedFuture(List.of()); }
    protected boolean isAvailable() { return false; }
    @Override public void dispose() {}
}
