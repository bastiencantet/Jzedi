package com.intellij.execution.util;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.execution.process.CapturingProcessHandler;
import com.intellij.execution.process.ProcessOutput;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class ExecUtil {
    public static final ExecUtil INSTANCE = new ExecUtil();
    private ExecUtil() {}

    public static ProcessOutput execAndGetOutput(GeneralCommandLine command) throws ExecutionException {
        return execAndGetOutput(command, 0);
    }
    public static ProcessOutput execAndGetOutput(GeneralCommandLine command, int timeout) throws ExecutionException {
        return new CapturingProcessHandler(command).runProcess(timeout);
    }
    public static String execAndGetOutput(GeneralCommandLine command, String defaultValue) {
        try {
            var output = execAndGetOutput(command);
            return output.getExitCode() == 0 && !output.isTimeout() && !output.isCancelled() ? output.getStdout() : defaultValue;
        } catch (ExecutionException unavailable) { return defaultValue; }
    }
    public static String execAndReadLine(GeneralCommandLine command) {
        var output = execAndGetOutput(command, "");
        return output.lines().findFirst().orElse("");
    }
    public static String loadTemplate(ClassLoader loader, String resource, Map<String, String> replacements) throws IOException {
        try (var input = loader.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing template resource " + resource);
            byte[] data = input.readNBytes(1_048_577);
            if (data.length > 1_048_576) throw new IOException("Template exceeds bridge limits");
            var result = new String(data, StandardCharsets.UTF_8);
            for (var entry : replacements.entrySet()) result = result.replace(entry.getKey(), entry.getValue());
            return result;
        }
    }
}
