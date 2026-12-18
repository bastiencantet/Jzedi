package com.intellij.openapi.util;

import static java.lang.annotation.ElementType.*;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import kotlin.annotation.AnnotationTarget;
import org.jetbrains.annotations.Nls;

public final class NlsContexts {
    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "attribute.descriptor")
    public @interface AttributeDescriptor {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "border.title")
    public @interface BorderTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({FIELD, METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER,
            AnnotationTarget.FIELD
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "button")
    public @interface Button {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "checkbox")
    public @interface Checkbox {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "column.name")
    public @interface ColumnName {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "command.name")
    public @interface Command {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "configurable.name")
    public @interface ConfigurableName {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "text")
    public @interface DetailedDescription {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, LOCAL_VARIABLE, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER,
            AnnotationTarget.LOCAL_VARIABLE
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "dialog.message")
    public @interface DialogMessage {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({FIELD, METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER,
            AnnotationTarget.FIELD
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "dialog.title")
    public @interface DialogTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "hint.text")
    public @interface HintText {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "label")
    public @interface Label {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "link.label")
    public @interface LinkLabel {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "list.item")
    public @interface ListItem {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "modal.progress.title")
    public @interface ModalProgressTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "notification.content")
    public @interface NotificationContent {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "notification.subtitle")
    public @interface NotificationSubtitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "notification.on.tool.window.title")
    public @interface NotificationTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "parsing.error")
    public @interface ParsingError {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "popup.advertisement")
    public @interface PopupAdvertisement {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "popup.content")
    public @interface PopupContent {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "popup.title")
    public @interface PopupTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "progress.details")
    public @interface ProgressDetails {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "progress.text")
    public @interface ProgressText {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "progress.title")
    public @interface ProgressTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "radio")
    public @interface RadioButton {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "separator")
    public @interface Separator {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "status.bar.text")
    public @interface StatusBarText {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "status.text")
    public @interface StatusText {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "system.notification.text")
    public @interface SystemNotificationText {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "system.notification.title")
    public @interface SystemNotificationTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({FIELD, METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER,
            AnnotationTarget.FIELD
    })
    @Nls(capitalization = Nls.Capitalization.Title)
    @NlsContext(prefix = "tab.title")
    public @interface TabTitle {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target({METHOD, PARAMETER, TYPE_PARAMETER, TYPE_USE})
    @kotlin.annotation.Target(allowedTargets = {
            AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.VALUE_PARAMETER,
            AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER
    })
    @Nls(capitalization = Nls.Capitalization.Sentence)
    @NlsContext(prefix = "tooltip")
    public @interface Tooltip {}
}
