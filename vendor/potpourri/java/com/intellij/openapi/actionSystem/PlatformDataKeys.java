package com.intellij.openapi.actionSystem;

import com.intellij.ide.CopyProvider;
import com.intellij.ide.CutProvider;
import com.intellij.ide.DeleteProvider;
import com.intellij.ide.ExporterToTextFile;
import com.intellij.ide.PasteProvider;
import com.intellij.ide.TreeExpander;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.ContentManager;
import java.awt.Point;
import java.awt.Rectangle;

public class PlatformDataKeys extends PlatformCoreDataKeys {
    public static final DataKey<CopyProvider> COPY_PROVIDER = DataKey.create("copyProvider");
    public static final DataKey<CutProvider> CUT_PROVIDER = DataKey.create("cutProvider");
    public static final DataKey<PasteProvider> PASTE_PROVIDER = DataKey.create("pasteProvider");
    public static final DataKey<DeleteProvider> DELETE_ELEMENT_PROVIDER = DataKey.create("deleteElementProvider");
    public static final DataKey<Rectangle> DOMINANT_HINT_AREA_RECTANGLE = DataKey.create("dominant.hint.rectangle");
    public static final DataKey<ContentManager> CONTENT_MANAGER = DataKey.create("contentManager");
    public static final DataKey<ContentManager> NONEMPTY_CONTENT_MANAGER = DataKey.create("nonemptyContentManager");
    public static final DataKey<ContentManager> TOOL_WINDOW_CONTENT_MANAGER = DataKey.create("toolWindowContentManager");
    public static final DataKey<ToolWindow> TOOL_WINDOW = DataKey.create("TOOL_WINDOW");
    public static final DataKey<String> TOOL_WINDOW_ID = DataKey.create("TOOL_WINDOW_ID");
    public static final DataKey<ToolWindow[]> LAST_ACTIVE_TOOL_WINDOWS = DataKey.create("LAST_ACTIVE_TOOL_WINDOWS");
    public static final DataKey<FileEditor> LAST_ACTIVE_FILE_EDITOR = DataKey.create("LAST_ACTIVE_FILE_EDITOR");
    public static final DataKey<StatusBar> STATUS_BAR = DataKey.create("STATUS_BAR");
    public static final DataKey<TreeExpander> TREE_EXPANDER = DataKey.create("treeExpander");
    public static final DataKey<Boolean> TREE_EXPANDER_HIDE_ACTIONS_IF_NO_EXPANDER = DataKey.create("treeExpanderHideActions");
    public static final DataKey<ExporterToTextFile> EXPORTER_TO_TEXT_FILE = DataKey.create("exporterToTextFile");
    public static final DataKey<Disposable> UI_DISPOSABLE = DataKey.create("ui.disposable");
    public static final DataKey<ModalityState> MODALITY_STATE = DataKey.create(Names.MODALITY_STATE_KEY_NAME);
    public static final DataKey<String> PREDEFINED_TEXT = DataKey.create("predefined.text.value");
    public static final DataKey<String> SPEED_SEARCH_TEXT = DataKey.create(Names.SPEED_SEARCH_TEXT_KEY_NAME);
    public static final DataKey<Object> SPEED_SEARCH_COMPONENT = DataKey.create(Names.SPEED_SEARCH_COMPONENT_KEY_NAME);
    public static final DataKey<Point> CONTEXT_MENU_POINT = DataKey.create("contextMenuPoint");

    // Keep the key names available even though the bridge has no popup or speed-search locator API.
    public static final DataKey<?> SPEED_SEARCH_LOCATOR = DataKey.create("speed.search.locator");
    public static final DataKey<?> CONTEXT_MENU_LOCATOR = DataKey.create("contextMenuLocator");

    public interface Names {
        String MODALITY_STATE_KEY_NAME = "ModalityState";
        String SPEED_SEARCH_TEXT_KEY_NAME = "speed.search.text";
        String SPEED_SEARCH_COMPONENT_KEY_NAME = "speed.search.component";
    }
}
