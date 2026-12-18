package com.intellij.execution;

public interface KillableProcess {
    boolean canKillProcess();
    void killProcess();
}
