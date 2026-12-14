package com.intellij.ide.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.util.messages.Topic;
import javax.swing.UIManager;

/** The Swing look and feel used by the hosted controls. */
public abstract class LafManager {
    private static final LafManager instance = new LafManager() {
        @Override public UIManager.LookAndFeelInfo[] getInstalledLookAndFeels() {
            return UIManager.getInstalledLookAndFeels();
        }

        @Override public UIManager.LookAndFeelInfo getCurrentLookAndFeel() {
            var laf = UIManager.getLookAndFeel();
            return laf == null ? null : new UIManager.LookAndFeelInfo(laf.getName(), laf.getClass().getName());
        }
    };

    static Topic<LafManagerListener> lookAndFeelTopic() {
        var topic = new Topic<>(LafManagerListener.class, Topic.BroadcastDirection.NONE);
        UIManager.addPropertyChangeListener(change -> {
            if ("lookAndFeel".equals(change.getPropertyName()) && change.getOldValue() != change.getNewValue())
                ApplicationManager.notifyLookAndFeelChanged(instance);
        });
        return topic;
    }

    public static LafManager getInstance() { return instance; }
    public abstract UIManager.LookAndFeelInfo[] getInstalledLookAndFeels();
    public abstract UIManager.LookAndFeelInfo getCurrentLookAndFeel();
}
