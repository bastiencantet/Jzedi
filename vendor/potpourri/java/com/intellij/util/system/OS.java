package com.intellij.util.system;

import com.intellij.openapi.util.SystemInfo;

public enum OS {
    Windows, macOS, Linux, Other;
    public static final OS CURRENT = SystemInfo.isWindows ? Windows :
        SystemInfo.isMac ? macOS : SystemInfo.isLinux ? Linux : Other;
}
