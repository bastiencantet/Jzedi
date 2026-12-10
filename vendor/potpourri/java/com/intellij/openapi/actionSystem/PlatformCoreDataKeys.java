package com.intellij.openapi.actionSystem;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import java.awt.Component;

public class PlatformCoreDataKeys extends CommonDataKeys {
    public static final DataKey<VirtualFile> PROJECT_FILE_DIRECTORY = DataKey.create("context.ProjectFileDirectory");
    public static final DataKey<Module> MODULE = DataKey.create("module");
    public static final DataKey<FileEditor> FILE_EDITOR = DataKey.create(Names.FILE_EDITOR_KEY_NAME);
    public static final DataKey<Boolean> IS_MODAL_CONTEXT = DataKey.create(Names.IS_MODAL_CONTEXT_KEY_NAME);
    public static final DataKey<String> HELP_ID = DataKey.create("helpId");
    public static final DataKey<Project> PROJECT_CONTEXT = DataKey.create("context.Project");
    public static final DataKey<Component> CONTEXT_COMPONENT = DataKey.create(Names.CONTEXT_COMPONENT_KEY_NAME);
    @Deprecated
    public static final DataKey<DataProvider> BGT_DATA_PROVIDER = DataKey.create("bgtDataProvider");
    public static final DataKey<Object> SELECTED_ITEM = DataKey.create("selectedItem");
    public static final DataKey<Object[]> SELECTED_ITEMS = DataKey.create("selectedItems");
    public static final DataKey<PsiElement[]> PSI_ELEMENT_ARRAY = DataKey.create("psi.Element.array");

    public interface Names {
        String FILE_EDITOR_KEY_NAME = "fileEditor";
        String CONTEXT_COMPONENT_KEY_NAME = "contextComponent";
        String IS_MODAL_CONTEXT_KEY_NAME = "isModalContext";
    }
}
