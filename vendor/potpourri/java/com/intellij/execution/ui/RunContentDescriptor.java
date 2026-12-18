package com.intellij.execution.ui;

import com.intellij.execution.DefaultExecutionResult;
import com.intellij.execution.ExecutionResult;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.process.ProcessHandler;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.ui.content.Content;
import java.util.Objects;
import javax.swing.Icon;
import javax.swing.JComponent;

public class RunContentDescriptor implements Disposable {
    public static final Key<RunContentDescriptor> DESCRIPTOR_KEY = Key.create("RunContentDescriptor");
    public static final Key<String> CONTENT_TOOL_WINDOW_ID_KEY = Key.create("RunContentToolWindowId");

    private final ExecutionConsole console;
    private ProcessHandler handler;
    private final JComponent component;
    private String name;
    private Icon icon;
    private final Runnable activation;
    private final AnAction[] restartActions;
    private Content attached;
    private String configurationName;
    private String configurationTypeId;
    private String toolWindowId;
    private long executionId;
    private boolean activateWhenAdded = true;
    private boolean selectedWhenAdded = true;
    private boolean reuseToolWindowActivation = true;
    private boolean autoFocus;
    private boolean disposed;
    private Computable<JComponent> focus;
    private RunnerLayoutUi layout;
    private RunContentDescriptorReusePolicy reusePolicy = RunContentDescriptorReusePolicy.DEFAULT;

    public RunContentDescriptor(ExecutionConsole console, ProcessHandler handler, JComponent component, String name) {
        this(console, handler, component, name, null);
    }
    public RunContentDescriptor(ExecutionConsole console, ProcessHandler handler, JComponent component, String name, Icon icon) {
        this(console, handler, component, name, icon, null);
    }
    public RunContentDescriptor(ExecutionConsole console, ProcessHandler handler, JComponent component, String name, Icon icon, Runnable activation) {
        this(console, handler, component, name, icon, activation, AnAction.EMPTY_ARRAY);
    }
    public RunContentDescriptor(ExecutionConsole console, ProcessHandler handler, JComponent component, String name, Icon icon,
            Runnable activation, AnAction[] restartActions) {
        this.console = console;
        this.handler = handler;
        this.component = Objects.requireNonNull(component);
        this.name = Objects.requireNonNull(name);
        this.icon = icon;
        this.activation = activation;
        this.restartActions = restartActions == null ? AnAction.EMPTY_ARRAY : restartActions.clone();
        focus = console == null ? () -> component : console::getPreferredFocusableComponent;
    }
    public RunContentDescriptor(RunProfile profile, ExecutionResult result, RunnerLayoutUi layout) {
        this(result.getExecutionConsole(), result.getProcessHandler(), profile.getName(), profile.getIcon(), layout,
                result instanceof DefaultExecutionResult value ? value.getRestartActions() : AnAction.EMPTY_ARRAY);
    }
    public RunContentDescriptor(ExecutionConsole console, ProcessHandler handler, String name, Icon icon, RunnerLayoutUi layout,
            AnAction[] restartActions) {
        this(console, handler, layout.getComponent(), name, icon, null, restartActions);
        this.layout = layout;
    }

    public ExecutionConsole getExecutionConsole() { return console; }
    public ProcessHandler getProcessHandler() { return handler; }
    public void setProcessHandler(ProcessHandler value) { handler = value; }
    public Runnable getActivationCallback() { return activation; }
    public AnAction[] getRestartActions() { return restartActions.clone(); }
    public JComponent getComponent() { return component; }
    public Icon getIcon() { return icon; }
    protected void setIcon(Icon value) { icon = value; }
    public String getDisplayName() { return name; }
    protected void setDisplayName(String value) {
        name = Objects.requireNonNull(value);
        if (attached != null) attached.setDisplayName(name);
    }
    public String getHelpId() { return console instanceof com.intellij.execution.impl.ConsoleViewImpl view ? view.getHelpId() : null; }
    public Content getAttachedContent() { return attached; }
    public void setAttachedContent(Content value) { attached = value; }
    public String getRunConfigurationName() { return configurationName; }
    public void setRunConfigurationName(String value) { configurationName = value; }
    public String getRunConfigurationTypeId() { return configurationTypeId; }
    public void setRunConfigurationTypeId(String value) { configurationTypeId = value; }
    public String getContentToolWindowId() { return toolWindowId; }
    public void setContentToolWindowId(String value) { toolWindowId = value; }
    public boolean isActivateToolWindowWhenAdded() { return activateWhenAdded; }
    public void setActivateToolWindowWhenAdded(boolean value) { activateWhenAdded = value; }
    public boolean isSelectContentWhenAdded() { return selectedWhenAdded; }
    public void setSelectContentWhenAdded(boolean value) { selectedWhenAdded = value; }
    public boolean isReuseToolWindowActivation() { return reuseToolWindowActivation; }
    public void setReuseToolWindowActivation(boolean value) { reuseToolWindowActivation = value; }
    public long getExecutionId() { return executionId; }
    public void setExecutionId(long value) { executionId = value; }
    public Computable<JComponent> getPreferredFocusComputable() { return focus; }
    public void setFocusComputable(Computable<JComponent> value) { focus = value; }
    public boolean isAutoFocusContent() { return autoFocus; }
    public void setAutoFocusContent(boolean value) { autoFocus = value; }
    public RunnerLayoutUi getRunnerLayoutUi() { return layout; }
    public void setRunnerLayoutUi(RunnerLayoutUi value) { layout = value; }
    public boolean isContentReuseProhibited() { return false; }
    public boolean isHiddenContent() { return false; }
    public boolean isDisposed() { return disposed; }
    public RunContentDescriptorReusePolicy getReusePolicy() { return reusePolicy; }
    public void setReusePolicy(RunContentDescriptorReusePolicy value) { reusePolicy = Objects.requireNonNull(value); }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        attached = null;
        try {
            if (layout instanceof Disposable owned) Disposer.dispose(owned);
        } finally {
            if (console != null) Disposer.dispose(console);
        }
    }

    @Override public String toString() { return getDisplayName(); }
}
