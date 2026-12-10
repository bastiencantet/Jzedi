package com.intellij.openapi.diagnostic;

public final class Logger {
    private final System.Logger logger;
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
    public void error(String message) { logger.log(System.Logger.Level.ERROR, message); }
    public void error(Throwable error) { logger.log(System.Logger.Level.ERROR, error.getMessage(), error); }
    public void error(String message, Throwable error) { logger.log(System.Logger.Level.ERROR, message, error); }
    public void warn(Throwable error) { logger.log(System.Logger.Level.WARNING, error.getMessage(), error); }
    public void warn(String message, Throwable error) { logger.log(System.Logger.Level.WARNING, message, error); }
    public boolean isDebugEnabled() { return logger.isLoggable(System.Logger.Level.DEBUG); }
}
