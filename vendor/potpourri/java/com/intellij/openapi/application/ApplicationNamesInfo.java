package com.intellij.openapi.application;

import java.util.Locale;

/** Names for the application that launched this bridge worker. */
public final class ApplicationNamesInfo {
    private static final ApplicationNamesInfo INSTANCE = new ApplicationNamesInfo();

    private ApplicationNamesInfo() {}

    public static ApplicationNamesInfo getInstance() { return INSTANCE; }
    public String getProductName() { return ApplicationInfo.getInstance().getHostName(); }
    public String getFullProductName() { return getProductName(); }
    public String getFullProductNameWithEdition() { return getFullProductName(); }
    public String getLowercaseProductName() { return getProductName().toLowerCase(Locale.ROOT); }
    public String getScriptName() { return getLowercaseProductName(); }
    public String getEditionName() { return null; }
    public String getMotto() { return ""; }
}
