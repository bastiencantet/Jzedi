package fleet.util.logging;

public interface BaseLogger {
    boolean isTraceEnabled();
    void trace(Object message);
    boolean isDebugEnabled();
    void debug(Object message);
    boolean isInfoEnabled();
    void info(Object message);
    boolean isWarnEnabled();
    void warn(Object message);
    boolean isErrorEnabled();
    void error(Object message);
    void error(Throwable cause, Object message);
    static void error$default(BaseLogger logger, Throwable cause, Object message, int mask, Object marker) {
        logger.error((mask & 1) == 0 ? cause : null, (mask & 2) == 0 ? message : null);
    }
}
