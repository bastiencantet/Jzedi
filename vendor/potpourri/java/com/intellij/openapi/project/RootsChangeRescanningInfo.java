package com.intellij.openapi.project;

public interface RootsChangeRescanningInfo {
    RootsChangeRescanningInfo TOTAL_RESCAN = new RootsChangeRescanningInfo() {};
    RootsChangeRescanningInfo RESCAN_DEPENDENCIES_IF_NEEDED = new RootsChangeRescanningInfo() {};
    RootsChangeRescanningInfo NO_RESCAN_NEEDED = new RootsChangeRescanningInfo() {};
}
