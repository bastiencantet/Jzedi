package com.intellij.openapi.vcs;

import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;

public class VcsException extends Exception {
    public static final VcsException[] EMPTY_ARRAY = new VcsException[0];

    private final List<String> messages;
    private boolean warning;
    private transient VirtualFile virtualFile;

    public VcsException(String message) { this(message, null); }

    public VcsException(Throwable cause) {
        this(getMessage(cause), cause);
    }

    public VcsException(String message, Throwable cause) {
        super(message, cause);
        messages = message == null ? List.of() : List.of(message);
    }

    public VcsException(List<String> messages) {
        super(String.join("\n", messages));
        this.messages = List.copyOf(messages);
    }

    public static String getMessage(Throwable cause) {
        if (cause == null) return null;
        String message = cause.getLocalizedMessage();
        return message == null ? cause.toString() : message;
    }

    public String[] getMessages() { return messages.toArray(String[]::new); }
    public boolean isWarning() { return warning; }
    public void setIsWarning(boolean warning) { this.warning = warning; }
    public VirtualFile getVirtualFile() { return virtualFile; }
    public void setVirtualFile(VirtualFile file) { virtualFile = file; }
}
