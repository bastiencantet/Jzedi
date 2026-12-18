package com.intellij.ide.ui;

import com.intellij.openapi.components.BaseState;
import java.util.Objects;

public final class UISettingsState extends BaseState {
    // The bridge settings store reads public scalar fields from state beans.
    public boolean hideToolStripes = false;
    public boolean reuseNotModifiedTabs = false;
    public boolean openTabsInMainWindow = false;
    public boolean openInPreviewTabIfPossible = false;
    public boolean wideScreenSupport = false;
    public boolean showMainToolbar = false;
    public boolean showNewMainToolbar = true;
    public boolean showStatusBar = true;
    public boolean showMainMenu = true;
    public boolean showNavigationBar = true;
    public boolean showMembersInNavigationBar = true;
    public boolean showFileIconInTabs = true;
    public boolean hideKnownExtensionInTabs = false;
    public boolean showTreeIndentGuides = false;
    public boolean compactTreeIndents = false;
    public boolean useContrastScrollBars = false;
    public boolean showTabsTooltips = true;
    public boolean showDirectoryForNonUniqueFilenames = true;
    public boolean smoothScrolling = true;
    public boolean mergeEqualStackTraces = true;
    public boolean showDumpItemsHierarchy = false;
    public boolean showOnlyPlatformThreads = false;
    public boolean presentationMode = false;
    public boolean overrideLafFonts = false;
    public boolean disableMnemonics = false;
    public boolean disableMnemonicsInControls = false;
    public int recentFilesLimit = 50;
    public int editorTabLimit = 30;
    public int editorTabPlacement = 1;
    public int maxLookupWidth = 500;
    public UIDensity uiDensity = UIDensity.DEFAULT;
    public ColorBlindness colorBlindness = null;

    public boolean getHideToolStripes() { return hideToolStripes; }
    public void setHideToolStripes(boolean value) {
        if (hideToolStripes != value) {
            hideToolStripes = value;
            incrementModificationCount();
        }
    }
    public boolean getReuseNotModifiedTabs() { return reuseNotModifiedTabs; }
    public void setReuseNotModifiedTabs(boolean value) {
        if (reuseNotModifiedTabs != value) {
            reuseNotModifiedTabs = value;
            incrementModificationCount();
        }
    }
    public boolean getOpenTabsInMainWindow() { return openTabsInMainWindow; }
    public void setOpenTabsInMainWindow(boolean value) {
        if (openTabsInMainWindow != value) {
            openTabsInMainWindow = value;
            incrementModificationCount();
        }
    }
    public boolean getOpenInPreviewTabIfPossible() { return openInPreviewTabIfPossible; }
    public void setOpenInPreviewTabIfPossible(boolean value) {
        if (openInPreviewTabIfPossible != value) {
            openInPreviewTabIfPossible = value;
            incrementModificationCount();
        }
    }
    public boolean getWideScreenSupport() { return wideScreenSupport; }
    public void setWideScreenSupport(boolean value) {
        if (wideScreenSupport != value) {
            wideScreenSupport = value;
            incrementModificationCount();
        }
    }
    public boolean getShowMainToolbar() { return showMainToolbar; }
    public void setShowMainToolbar(boolean value) {
        if (showMainToolbar != value) {
            showMainToolbar = value;
            incrementModificationCount();
        }
    }
    public boolean getShowNewMainToolbar() { return showNewMainToolbar; }
    public void setShowNewMainToolbar(boolean value) {
        if (showNewMainToolbar != value) {
            showNewMainToolbar = value;
            incrementModificationCount();
        }
    }
    public boolean getShowStatusBar() { return showStatusBar; }
    public void setShowStatusBar(boolean value) {
        if (showStatusBar != value) {
            showStatusBar = value;
            incrementModificationCount();
        }
    }
    public boolean getShowMainMenu() { return showMainMenu; }
    public void setShowMainMenu(boolean value) {
        if (showMainMenu != value) {
            showMainMenu = value;
            incrementModificationCount();
        }
    }
    public boolean getShowNavigationBar() { return showNavigationBar; }
    public void setShowNavigationBar(boolean value) {
        if (showNavigationBar != value) {
            showNavigationBar = value;
            incrementModificationCount();
        }
    }
    public boolean getShowMembersInNavigationBar() { return showMembersInNavigationBar; }
    public void setShowMembersInNavigationBar(boolean value) {
        if (showMembersInNavigationBar != value) {
            showMembersInNavigationBar = value;
            incrementModificationCount();
        }
    }
    public boolean getShowFileIconInTabs() { return showFileIconInTabs; }
    public void setShowFileIconInTabs(boolean value) {
        if (showFileIconInTabs != value) {
            showFileIconInTabs = value;
            incrementModificationCount();
        }
    }
    public boolean getHideKnownExtensionInTabs() { return hideKnownExtensionInTabs; }
    public void setHideKnownExtensionInTabs(boolean value) {
        if (hideKnownExtensionInTabs != value) {
            hideKnownExtensionInTabs = value;
            incrementModificationCount();
        }
    }
    public boolean getShowTreeIndentGuides() { return showTreeIndentGuides; }
    public void setShowTreeIndentGuides(boolean value) {
        if (showTreeIndentGuides != value) {
            showTreeIndentGuides = value;
            incrementModificationCount();
        }
    }
    public boolean getCompactTreeIndents() { return compactTreeIndents; }
    public void setCompactTreeIndents(boolean value) {
        if (compactTreeIndents != value) {
            compactTreeIndents = value;
            incrementModificationCount();
        }
    }
    public boolean getUseContrastScrollBars() { return useContrastScrollBars; }
    public void setUseContrastScrollBars(boolean value) {
        if (useContrastScrollBars != value) {
            useContrastScrollBars = value;
            incrementModificationCount();
        }
    }
    public boolean getShowTabsTooltips() { return showTabsTooltips; }
    public void setShowTabsTooltips(boolean value) {
        if (showTabsTooltips != value) {
            showTabsTooltips = value;
            incrementModificationCount();
        }
    }
    public boolean getShowDirectoryForNonUniqueFilenames() { return showDirectoryForNonUniqueFilenames; }
    public void setShowDirectoryForNonUniqueFilenames(boolean value) {
        if (showDirectoryForNonUniqueFilenames != value) {
            showDirectoryForNonUniqueFilenames = value;
            incrementModificationCount();
        }
    }
    public boolean getSmoothScrolling() { return smoothScrolling; }
    public void setSmoothScrolling(boolean value) {
        if (smoothScrolling != value) {
            smoothScrolling = value;
            incrementModificationCount();
        }
    }
    public boolean getMergeEqualStackTraces() { return mergeEqualStackTraces; }
    public void setMergeEqualStackTraces(boolean value) {
        if (mergeEqualStackTraces != value) {
            mergeEqualStackTraces = value;
            incrementModificationCount();
        }
    }
    public boolean getShowDumpItemsHierarchy() { return showDumpItemsHierarchy; }
    public void setShowDumpItemsHierarchy(boolean value) {
        if (showDumpItemsHierarchy != value) {
            showDumpItemsHierarchy = value;
            incrementModificationCount();
        }
    }
    public boolean getShowOnlyPlatformThreads() { return showOnlyPlatformThreads; }
    public void setShowOnlyPlatformThreads(boolean value) {
        if (showOnlyPlatformThreads != value) {
            showOnlyPlatformThreads = value;
            incrementModificationCount();
        }
    }
    public boolean getPresentationMode() { return presentationMode; }
    public void setPresentationMode(boolean value) {
        if (presentationMode != value) {
            presentationMode = value;
            incrementModificationCount();
        }
    }
    public boolean getOverrideLafFonts() { return overrideLafFonts; }
    public void setOverrideLafFonts(boolean value) {
        if (overrideLafFonts != value) {
            overrideLafFonts = value;
            incrementModificationCount();
        }
    }
    public boolean getDisableMnemonics() { return disableMnemonics; }
    public void setDisableMnemonics(boolean value) {
        if (disableMnemonics != value) {
            disableMnemonics = value;
            incrementModificationCount();
        }
    }
    public boolean getDisableMnemonicsInControls() { return disableMnemonicsInControls; }
    public void setDisableMnemonicsInControls(boolean value) {
        if (disableMnemonicsInControls != value) {
            disableMnemonicsInControls = value;
            incrementModificationCount();
        }
    }
    public int getRecentFilesLimit() { return recentFilesLimit; }
    public void setRecentFilesLimit(int value) {
        if (recentFilesLimit != value) {
            recentFilesLimit = value;
            incrementModificationCount();
        }
    }
    public int getEditorTabLimit() { return editorTabLimit; }
    public void setEditorTabLimit(int value) {
        if (editorTabLimit != value) {
            editorTabLimit = value;
            incrementModificationCount();
        }
    }
    public int getEditorTabPlacement() { return editorTabPlacement; }
    public void setEditorTabPlacement(int value) {
        if (editorTabPlacement != value) {
            editorTabPlacement = value;
            incrementModificationCount();
        }
    }
    public int getMaxLookupWidth() { return maxLookupWidth; }
    public void setMaxLookupWidth(int value) {
        if (maxLookupWidth != value) {
            maxLookupWidth = value;
            incrementModificationCount();
        }
    }
    public UIDensity getUiDensity() { return uiDensity; }
    public void setUiDensity(UIDensity value) {
        Objects.requireNonNull(value);
        if (uiDensity != value) {
            uiDensity = value;
            incrementModificationCount();
        }
    }
    public ColorBlindness getColorBlindness() { return colorBlindness; }
    public void setColorBlindness(ColorBlindness value) {
        if (colorBlindness != value) {
            colorBlindness = value;
            incrementModificationCount();
        }
    }

    UISettingsState copy() {
        var result = new UISettingsState();
        result.hideToolStripes = hideToolStripes;
        result.reuseNotModifiedTabs = reuseNotModifiedTabs;
        result.openTabsInMainWindow = openTabsInMainWindow;
        result.openInPreviewTabIfPossible = openInPreviewTabIfPossible;
        result.wideScreenSupport = wideScreenSupport;
        result.showMainToolbar = showMainToolbar;
        result.showNewMainToolbar = showNewMainToolbar;
        result.showStatusBar = showStatusBar;
        result.showMainMenu = showMainMenu;
        result.showNavigationBar = showNavigationBar;
        result.showMembersInNavigationBar = showMembersInNavigationBar;
        result.showFileIconInTabs = showFileIconInTabs;
        result.hideKnownExtensionInTabs = hideKnownExtensionInTabs;
        result.showTreeIndentGuides = showTreeIndentGuides;
        result.compactTreeIndents = compactTreeIndents;
        result.useContrastScrollBars = useContrastScrollBars;
        result.showTabsTooltips = showTabsTooltips;
        result.showDirectoryForNonUniqueFilenames = showDirectoryForNonUniqueFilenames;
        result.smoothScrolling = smoothScrolling;
        result.mergeEqualStackTraces = mergeEqualStackTraces;
        result.showDumpItemsHierarchy = showDumpItemsHierarchy;
        result.showOnlyPlatformThreads = showOnlyPlatformThreads;
        result.presentationMode = presentationMode;
        result.overrideLafFonts = overrideLafFonts;
        result.disableMnemonics = disableMnemonics;
        result.disableMnemonicsInControls = disableMnemonicsInControls;
        result.recentFilesLimit = recentFilesLimit;
        result.editorTabLimit = editorTabLimit;
        result.editorTabPlacement = editorTabPlacement;
        result.maxLookupWidth = maxLookupWidth;
        result.uiDensity = uiDensity;
        result.colorBlindness = colorBlindness;
        return result;
    }
}
