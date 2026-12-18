package com.intellij.ui.popup;

import com.intellij.openapi.project.Project;

public abstract class WizardPopup extends SwingPopup {
    protected WizardPopup() {}
    protected WizardPopup(Project project) { super(project); }
}
