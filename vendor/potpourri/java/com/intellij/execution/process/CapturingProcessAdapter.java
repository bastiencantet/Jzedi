package com.intellij.execution.process;

import com.intellij.openapi.util.Key;
import java.util.Objects;

public class CapturingProcessAdapter extends ProcessAdapter {
    private final ProcessOutput output;

    public CapturingProcessAdapter() { this(new ProcessOutput()); }
    public CapturingProcessAdapter(ProcessOutput output) { this.output = Objects.requireNonNull(output); }
    @Override public void onTextAvailable(ProcessEvent event, Key<?> type) { addToOutput(event.getText(), type); }
    protected void addToOutput(String text, Key<?> type) {
        if (type == ProcessOutputTypes.STDERR || ProcessOutputType.isStderr(type)) output.appendStderr(text);
        else if (type == ProcessOutputTypes.STDOUT || ProcessOutputType.isStdout(type)) output.appendStdout(text);
    }
    @Override public void processTerminated(ProcessEvent event) { output.setExitCode(event.getExitCode()); }
    public ProcessOutput getOutput() { return output; }
}
