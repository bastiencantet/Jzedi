package com.intellij.remoteServer.runtime.log;

import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.ProcessHandler;

public interface LoggingHandler {
    void print(String text);
    void printHyperlink(String text);
    void printHyperlink(String text, HyperlinkInfo hyperlink);
    void attachToProcess(ProcessHandler process);
    void clear();
    void scrollTo(int offset);
}
