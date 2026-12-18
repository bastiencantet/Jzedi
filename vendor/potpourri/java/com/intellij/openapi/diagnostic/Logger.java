package com.intellij.openapi.diagnostic;

public class Logger {
    private final System.Logger logger;
    public Logger() { logger = System.getLogger(getClass().getName()); }
    private Logger(String name) { logger = System.getLogger(name); }
    public static Logger getInstance(Class<?> type) { return getInstance(type.getName()); }
    public static Logger getInstance(String name) { return new Logger(name); }
    public void warn(String message) { logger.log(System.Logger.Level.WARNING, message); }
    public void warnWithDebug(String message, Throwable error) {
        if (isDebugEnabled()) debug(message, error);
        else warn(message + " (" + error + ")");
    }
    public void info(String message) { logger.log(System.Logger.Level.INFO, message); }
    public void info(Throwable error) { logger.log(System.Logger.Level.INFO, error.getMessage(), error); }
    public void info(String message, Throwable error) { logger.log(System.Logger.Level.INFO, message, error); }
    public void debug(String message, Throwable error) { logger.log(System.Logger.Level.DEBUG, message, error); }
    public void debug(Throwable error) { logger.log(System.Logger.Level.DEBUG, error.getMessage(), error); }
    public void debug(String message) { logger.log(System.Logger.Level.DEBUG, message); }
    public void error(String message) {
        // A cancelled coroutine can reach a failed invariant before its next suspension.
        com.intellij.openapi.application.CoroutineCancellation.checkActive();
        error(message, null);
    }
    public void error(Throwable error) { error(error.getMessage(), error); }
    public void error(String message, Throwable error) {
        logger.log(System.Logger.Level.ERROR, message, error);
        potpourri.WindowPool.reportLoggedError(message == null ? "Unknown error" : message, error);
    }
    public void error(String message, Throwable error, Attachment... attachments) {
        error(message, error);
    }
    public void warn(Throwable error) { logger.log(System.Logger.Level.WARNING, error.getMessage(), error); }
    public void warn(String message, Throwable error) { logger.log(System.Logger.Level.WARNING, message, error); }
    public boolean isTraceEnabled() { return logger.isLoggable(System.Logger.Level.TRACE); }
    public void trace(String message) { logger.log(System.Logger.Level.TRACE, message); }
    public void trace(Throwable failure) { logger.log(System.Logger.Level.TRACE, failure.getMessage(), failure); }
    public void debug(String message, Object... details) {
        if (isDebugEnabled()) debug(message + java.util.Arrays.toString(details));
    }
    public boolean assertTrue(boolean condition) { return assertTrue(condition, "Assertion failed"); }
    public boolean assertTrue(boolean condition, Object message) {
        if (!condition) error(String.valueOf(message));
        return condition;
    }
    public boolean isDebugEnabled() { return logger.isLoggable(System.Logger.Level.DEBUG); }
}
