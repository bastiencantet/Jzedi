package com.intellij.codeInsight.template;

import com.intellij.codeInsight.template.impl.TemplateManagerImpl;
import com.intellij.codeInsight.template.impl.TemplateState;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.util.PairProcessor;
import com.intellij.util.messages.Topic;
import java.util.Map;
import java.util.Objects;

public abstract class TemplateManager {
    public static final Topic<TemplateManagerListener> TEMPLATE_STARTED_TOPIC =
            Topic.create("Live template started", TemplateManagerListener.class, Topic.BroadcastDirection.NONE);

    public static TemplateManager getInstance(Project project) {
        Objects.requireNonNull(project);
        var owner = potpourri.WindowPool.currentWindowProject();
        if (project.isDisposed() || owner != null && owner != project) {
            throw new IllegalStateException("The template project is closed or belongs to another worker");
        }
        return project.getService(TemplateManagerImpl.class);
    }

    public abstract TemplateState runTemplate(Editor editor, Template template);
    public abstract void startTemplate(Editor editor, Template template);
    public abstract void startTemplate(Editor editor, String selection, Template template);
    public abstract void startTemplate(Editor editor, Template template, TemplateEditingListener listener);
    public abstract void startTemplate(Editor editor, Template template, boolean inSeparateCommand,
            Map<String, String> predefined, TemplateEditingListener listener);
    public abstract void startTemplate(Editor editor, Template template, TemplateEditingListener listener,
            PairProcessor<? super String, ? super String> processor);
    public abstract boolean startTemplate(Editor editor, char shortcut);
    public abstract Template createTemplate(String key, String group);
    public abstract Template createTemplate(String key, String group, String text);
    public abstract Template getActiveTemplate(Editor editor);
    public abstract boolean finishTemplate(Editor editor);
}
