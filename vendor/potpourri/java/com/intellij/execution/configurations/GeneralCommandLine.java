package com.intellij.execution.configurations;

import com.intellij.execution.process.ProcessNotCreatedException;
import com.intellij.execution.process.WindowProcesses;
import java.io.IOException;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Keep arguments separate from the human-readable command preview. */
public class GeneralCommandLine {
    public enum ParentEnvironmentType { NONE, SYSTEM, CONSOLE }

    private String executable;
    private File workDirectory;
    private File input;
    private Charset charset = StandardCharsets.UTF_8;
    private ParentEnvironmentType parentEnvironment = ParentEnvironmentType.CONSOLE;
    private final List<String> parameters = new ArrayList<>();
    private final Map<String, String> environment = new LinkedHashMap<>();

    public GeneralCommandLine() {}
    public GeneralCommandLine(String... command) { this(List.of(command)); }
    public GeneralCommandLine(List<String> command) {
        if (!command.isEmpty()) {
            withExePath(command.get(0));
            addParameters(command.subList(1, command.size()));
        }
    }
    public String getExePath() { return executable; }
    public GeneralCommandLine withExePath(String value) {
        executable = Objects.requireNonNull(value);
        return this;
    }
    public void addParameter(String value) { parameters.add(Objects.requireNonNull(value)); }
    public void addParameters(List<String> values) { parameters.addAll(List.copyOf(values)); }
    public void addParameters(String... values) { addParameters(List.of(values)); }
    public GeneralCommandLine withParameters(String... values) { addParameters(values); return this; }
    public GeneralCommandLine withParameters(List<String> values) { addParameters(values); return this; }
    public GeneralCommandLine withEnvironment(Map<String, String> values) {
        environment.putAll(values);
        return this;
    }
    public GeneralCommandLine withParentEnvironmentType(ParentEnvironmentType type) {
        parentEnvironment = Objects.requireNonNull(type);
        return this;
    }

    public ParentEnvironmentType getParentEnvironmentType() { return parentEnvironment; }

    public GeneralCommandLine withInput(File file) {
        input = file;
        return this;
    }

    public GeneralCommandLine withWorkDirectory(String directory) {
        workDirectory = directory == null ? null : new File(directory);
        return this;
    }

    public GeneralCommandLine withCharset(Charset value) {
        charset = Objects.requireNonNull(value);
        return this;
    }

    public Charset getCharset() { return charset; }

    public Map<String, String> getEnvironment() { return environment; }
    public List<String> getCommandLineList(String override) {
        List<String> result = new ArrayList<>();
        String program = override == null ? executable : override;
        if (program != null) result.add(program);
        result.addAll(parameters);
        return result;
    }
    public String getPreparedCommandLine() {
        return getCommandLineList(null).stream().map(GeneralCommandLine::display)
            .collect(java.util.stream.Collectors.joining(" "));
    }
    public String getCommandLineString() { return getPreparedCommandLine(); }
    private static String display(String value) {
        if (value.matches("[a-zA-Z0-9_./:=,+@%-]+")) return value;
        return "'" + value.replace("'", "'\\''") + "'";
    }
    public Process createProcess() throws ProcessNotCreatedException {
        if (!Boolean.getBoolean("potpourri.commands")) {
            throw new ProcessNotCreatedException("Reopen in a dedicated window with commands enabled", this);
        }
        if (executable == null || executable.isBlank()) throw new ProcessNotCreatedException("Missing executable", this);
        try {
            var builder = new ProcessBuilder(getCommandLineList(null));
            if (workDirectory != null) builder.directory(workDirectory);
            if (input != null) builder.redirectInput(input);
            if (parentEnvironment == ParentEnvironmentType.NONE) builder.environment().clear();
            builder.environment().putAll(environment);
            var processes = com.intellij.openapi.application.ApplicationManager.getApplication()
                .getService(WindowProcesses.class);
            return startProcess(builder, processes);
        } catch (IOException | IllegalArgumentException error) {
            throw new ProcessNotCreatedException("Could not start " + executable + ": " + error.getMessage(), error);
        }
    }

    protected Process startProcess(ProcessBuilder builder, WindowProcesses owner) throws IOException {
        return owner.launch(builder);
    }
}
