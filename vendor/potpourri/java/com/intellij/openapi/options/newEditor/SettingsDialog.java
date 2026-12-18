package com.intellij.openapi.options.newEditor;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.awt.Component;
import java.util.List;
import javax.swing.Action;
import javax.swing.JComponent;

public class SettingsDialog extends DialogWrapper {
    private final String dimensionKey;
    private final ShowSettingsUtil.Session session;
    private final boolean showApplyButton;

    public SettingsDialog(Project project, String dimensionKey, Configurable page, boolean showApplyButton, boolean modal) {
        this(project, null, dimensionKey, page, showApplyButton, modal);
    }

    public SettingsDialog(Component parent, String dimensionKey, Configurable page, boolean showApplyButton, boolean modal) {
        this(parent == null ? null : com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT.getData(
                com.intellij.ide.DataManager.getInstance().getDataContext(parent)), parent, dimensionKey, page, showApplyButton, modal);
    }

    SettingsDialog(Project project, List<? extends ConfigurableGroup> groups, Configurable selected, String filter, boolean modal) {
        this(project, null, null, new ConfigurableNavigator(project, groups, selected), true, modal);
        if (filter != null && selected != null)
            Settings.KEY.getData(com.intellij.ide.DataManager.getInstance().getDataContext(session.form())).select(selected, filter);
    }

    private SettingsDialog(Project project, Component parent, String dimensionKey, Configurable page, boolean showApplyButton, boolean modal) {
        super(project, parent, true, modal ? IdeModalityType.IDE : IdeModalityType.MODELESS);
        this.dimensionKey = dimensionKey;
        this.showApplyButton = showApplyButton;
        session = ShowSettingsUtil.prepareSession(project, page);
        session.onClose(() -> { if (!session.isAccepted()) close(CANCEL_EXIT_CODE, false); });
        setTitle(session.title());
        try { init(); }
        catch (RuntimeException | Error failure) {
            session.cancel();
            throw failure;
        }
    }

    @Override protected JComponent createCenterPanel() { return session.form(); }
    @Override protected String getDimensionServiceKey() { return dimensionKey; }

    @Override protected Action[] createActions() {
        if (!showApplyButton) return super.createActions();
        return new Action[]{getOKAction(), new DialogWrapperAction("Apply") {
            @Override protected void doAction(java.awt.event.ActionEvent event) { apply(false); }
        }, getCancelAction()};
    }

    @Override protected void doOKAction() { apply(true); }

    private void apply(boolean close) {
        try {
            if (close) { session.apply(); close(OK_EXIT_CODE); }
            else session.applyChanges();
            setErrorText(null);
        } catch (ConfigurationException error) { setErrorText(error.getMessage()); }
    }

    @Override protected void dispose() {
        try { session.cancel(); }
        finally { super.dispose(); }
    }
}
