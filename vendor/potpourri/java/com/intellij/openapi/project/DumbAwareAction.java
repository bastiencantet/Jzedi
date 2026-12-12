package com.intellij.openapi.project;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.util.Consumer;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.Icon;

public abstract class DumbAwareAction extends AnAction implements DumbAware {
    public static DumbAwareAction create(Consumer<? super AnActionEvent> consumer) {
        Objects.requireNonNull(consumer);
        return new DumbAwareAction() {
            @Override public void actionPerformed(AnActionEvent event) {
                consumer.consume(event);
            }
        };
    }

    protected DumbAwareAction() {}
    protected DumbAwareAction(String text) { super(text); }
    protected DumbAwareAction(Icon icon) { super(icon); }
    protected DumbAwareAction(String text, String description, Icon icon) { super(text, description, icon); }

    protected DumbAwareAction(Supplier<String> text) {
        super(text);
    }

    protected DumbAwareAction(Supplier<String> text, Icon icon) {
        this(text);
        getTemplatePresentation().setIcon(icon);
    }

    protected DumbAwareAction(Supplier<String> text, Supplier<String> description) {
        this(text, description, null);
    }

    protected DumbAwareAction(Supplier<String> text, Supplier<String> description, Icon icon) {
        this(text, icon);
        getTemplatePresentation().setDescriptionSupplier(description);
    }
}
