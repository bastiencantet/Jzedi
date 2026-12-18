package com.intellij;

import com.intellij.openapi.util.SystemInfo;
import java.text.MessageFormat;
import java.util.ResourceBundle;
import java.util.function.Supplier;

public final class CommonBundle {
    private CommonBundle() {}

    public static String message(String key, Object... args) {
        String pattern = switch (key) {
            case "button.cancel" -> "Cancel";
            case "button.help" -> "Help";
            case "button.ok" -> "OK";
            case "button.yes" -> "&Yes";
            case "button.no" -> "&No";
            case "button.continue" -> "Con&tinue";
            case "button.yes.for.all" -> "Yes for &All";
            case "button.close" -> "&Close";
            case "button.apply" -> "&Apply";
            case "button.add.a" -> "&Add";
            case "button.add" -> "Add";
            case "button.remove" -> "Remove";
            case "button.edit" -> "Edit";
            case "button.delete" -> "Delete";
            case "title.error" -> "Error";
            case "title.warning" -> "Warning";
            case "tree.node.loading" -> "Loading…";
            case "title.settings", "action.settings.path.macOS.ventura" -> "Settings";
            case "action.settings.macOS.ventura" -> "Settings…";
            case "action.settings" -> "Se_ttings…";
            case "action.settings.description" -> "Edit application settings";
            case "action.settings.path" -> "File | Settings";
            default -> "!" + key + "!";
        };
        return args.length == 0 ? pattern : MessageFormat.format(pattern, args);
    }

    public static Supplier<String> messagePointer(String key, Object... args) {
        return () -> message(key, args);
    }
    public static String messageOrDefault(ResourceBundle bundle, String key, String fallback, Object... args) {
        return AbstractBundle.messageOrDefault(bundle, key, fallback, args);
    }
    public static String message(ResourceBundle bundle, String key, Object... args) {
        return AbstractBundle.message(bundle, key, args);
    }
    public static String getCancelButtonText() { return message("button.cancel"); }
    public static String getHelpButtonText() { return message("button.help"); }
    public static String getErrorTitle() { return message("title.error"); }
    public static String getWarningTitle() { return message("title.warning"); }
    public static String getLoadingTreeNodeText() { return message("tree.node.loading"); }
    public static String getOkButtonText() { return message("button.ok"); }
    public static String getYesButtonText() { return message("button.yes"); }
    public static String getNoButtonText() { return message("button.no"); }
    public static String getContinueButtonText() { return message("button.continue"); }
    public static String getYesForAllButtonText() { return message("button.yes.for.all"); }
    public static String getCloseButtonText() { return message("button.close"); }
    public static String getApplyButtonText() { return message("button.apply"); }
    public static String getAddButtonText() { return message("button.add.a"); }
    public static String settingsTitle() { return message("title.settings"); }
    public static String settingsAction() { return message(SystemInfo.isMac ? "action.settings.macOS.ventura" : "action.settings"); }
    public static String settingsActionDescription() { return message("action.settings.description"); }
    public static String settingsActionPath() { return message(SystemInfo.isMac ? "action.settings.path.macOS.ventura" : "action.settings.path"); }
}
