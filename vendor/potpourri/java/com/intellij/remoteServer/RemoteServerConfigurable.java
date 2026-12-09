package com.intellij.remoteServer;
import javax.swing.JComponent;

public abstract class RemoteServerConfigurable {
    public abstract JComponent createComponent();
    public abstract void apply();
    public abstract void reset();
    public abstract boolean isModified();
}
