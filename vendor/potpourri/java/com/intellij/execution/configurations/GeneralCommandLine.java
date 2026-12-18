package com.intellij.execution.configurations;

import com.intellij.execution.process.ProcessNotCreatedException;
import com.intellij.execution.process.WindowProcesses;
import java.io.IOException;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Keep arguments separate from the human-readable command preview. */
public class GeneralCommandLine extends UserDataHolderBase {
    public enum ParentEnvironmentType { NONE, SYSTEM, CONSOLE }

    private String executable;
    private File workDirectory;
    private File input;
    private Charset charset = StandardCharsets.UTF_8;
    private ParentEnvironmentType parentEnvironment = ParentEnvironmentType.CONSOLE;
    private final ParametersList parameters = new ParametersList();
    private boolean redirectErrorStream;
    private final Map<String, String> environment = new LinkedHashMap<>();

    public GeneralCommandLine() {}
    public GeneralCommandLine(String... command) { this(List.of(command)); }
    public GeneralCommandLine(List<String> command) {
        if (!command.isEmpty()) {
            withExePath(command.get(0));
            addParameters(command.subList(1, command.size()));
        }
    }
    protected GeneralCommandLine(GeneralCommandLine copy) {
        executable = copy.executable;
        workDirectory = copy.workDirectory;
        input = copy.input;
        charset = copy.charset;
        parentEnvironment = copy.parentEnvironment;
        redirectErrorStream = copy.redirectErrorStream;
        environment.putAll(copy.environment);
        copy.parameters.copyTo(parameters);
    }
    public String getExePath() { return executable; }
    public GeneralCommandLine withExePath(String value) {
        setExePath(value);
        return this;
    }
    public void setExePath(String value) { executable = value; }
    public ParametersList getParametersList() { return parameters; }
    public GeneralCommandLine withWrappingCommand(String program, String... options) {
        var oldProgram = getExePath();
        if (oldProgram != null) parameters.prepend(oldProgram);
        parameters.prependAll(options);
        return withExePath(program);
    }
    public void addParameter(String value) { parameters.add(Objects.requireNonNull(value)); }
    public void addParameters(List<String> values) { parameters.addAll(values); }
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

    public GeneralCommandLine withEnvironment(String name, String value) {
        environment.put(Objects.requireNonNull(name), Objects.requireNonNull(value));
        return this;
    }
    public boolean isPassParentEnvironment() { return parentEnvironment != ParentEnvironmentType.NONE; }
    public void setPassParentEnvironment(boolean value) {
        parentEnvironment = value ? ParentEnvironmentType.CONSOLE : ParentEnvironmentType.NONE;
    }
    public Map<String, String> getParentEnvironment() { return isPassParentEnvironment() ? System.getenv() : Map.of(); }
    public Map<String, String> getEffectiveEnvironment() {
        var result = new LinkedHashMap<>(getParentEnvironment());
        result.putAll(environment);
        return result;
    }
    public ParentEnvironmentType getParentEnvironmentType() { return parentEnvironment; }

    public GeneralCommandLine withInput(File file) {
        input = file;
        return this;
    }

    public File getWorkDirectory() { return workDirectory; }
    public Path getWorkingDirectory() { return workDirectory == null ? null : workDirectory.toPath(); }
    public void setWorkDirectory(File directory) { workDirectory = directory; }
    public void setWorkDirectory(String directory) { setWorkDirectory(directory == null ? null : new File(directory)); }
    public GeneralCommandLine withWorkDirectory(String directory) { setWorkDirectory(directory); return this; }
    public GeneralCommandLine withWorkDirectory(File directory) { setWorkDirectory(directory); return this; }
    public GeneralCommandLine withWorkingDirectory(Path directory) { return withWorkDirectory(directory == null ? null : directory.toFile()); }
    public File getInputFile() { return input; }
    public GeneralCommandLine withRedirectErrorStream(boolean value) { setRedirectErrorStream(value); return this; }
    public boolean isRedirectErrorStream() { return redirectErrorStream; }
    public void setRedirectErrorStream(boolean value) { redirectErrorStream = value; }

    public GeneralCommandLine withCharset(Charset value) {
        setCharset(value);
        return this;
    }

    public void setCharset(Charset value) { charset = Objects.requireNonNull(value); }

    public Charset getCharset() { return charset; }

    public Map<String, String> getEnvironment() { return environment; }
    public List<String> getCommandLineList(String override) {
        List<String> result = new ArrayList<>();
        String program = override == null ? executable : override;
        if (program != null) result.add(program);
        result.addAll(parameters.getList());
        return result;
    }
    public String getPreparedCommandLine() {
        return getCommandLineList(null).stream().map(GeneralCommandLine::display)
            .collect(java.util.stream.Collectors.joining(" "));
    }
    public String getCommandLineString() { return getPreparedCommandLine(); }
    public String getCommandLineString(String executable) {
        return getCommandLineList(executable).stream().map(GeneralCommandLine::display)
                .collect(java.util.stream.Collectors.joining(" "));
    }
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
            builder.redirectErrorStream(redirectErrorStream);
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
