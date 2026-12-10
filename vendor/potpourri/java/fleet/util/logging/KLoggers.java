package fleet.util.logging;

import kotlin.reflect.KClass;

public final class KLoggers {
    public static final KLoggers INSTANCE = new KLoggers();
    private KLoggers() {}

    public KLogger logger(KClass<?> type) {
        String name = type.getQualifiedName();
        var logger = System.getLogger(name == null ? type.toString() : name);
        return new KLogger(new BaseLogger() {
            public boolean isTraceEnabled() { return logger.isLoggable(System.Logger.Level.TRACE); }
            public void trace(Object message) { logger.log(System.Logger.Level.TRACE, String.valueOf(message)); }
            public boolean isDebugEnabled() { return logger.isLoggable(System.Logger.Level.DEBUG); }
            public void debug(Object message) { logger.log(System.Logger.Level.DEBUG, String.valueOf(message)); }
            public boolean isInfoEnabled() { return logger.isLoggable(System.Logger.Level.INFO); }
            public void info(Object message) { logger.log(System.Logger.Level.INFO, String.valueOf(message)); }
            public boolean isWarnEnabled() { return logger.isLoggable(System.Logger.Level.WARNING); }
            public void warn(Object message) { logger.log(System.Logger.Level.WARNING, String.valueOf(message)); }
            public boolean isErrorEnabled() { return logger.isLoggable(System.Logger.Level.ERROR); }
            public void error(Object message) { logger.log(System.Logger.Level.ERROR, String.valueOf(message)); }
            public void error(Throwable cause, Object message) {
                if (cause == null) error(message);
                else logger.log(System.Logger.Level.ERROR, message == null ? cause.toString() : message.toString(), cause);
            }
        });
    }
}
