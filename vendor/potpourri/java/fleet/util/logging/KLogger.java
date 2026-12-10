package fleet.util.logging;

public final class KLogger implements BaseLogger {
    private final BaseLogger delegate;
    public KLogger(BaseLogger delegate) { this.delegate = delegate; }
    public boolean isTraceEnabled() { return delegate.isTraceEnabled(); }
    public void trace(Object message) { delegate.trace(message); }
    public boolean isDebugEnabled() { return delegate.isDebugEnabled(); }
    public void debug(Object message) { delegate.debug(message); }
    public boolean isInfoEnabled() { return delegate.isInfoEnabled(); }
    public void info(Object message) { delegate.info(message); }
    public boolean isWarnEnabled() { return delegate.isWarnEnabled(); }
    public void warn(Object message) { delegate.warn(message); }
    public boolean isErrorEnabled() { return delegate.isErrorEnabled(); }
    public void error(Object message) { delegate.error(message); }
    public void error(Throwable cause, Object message) { delegate.error(cause, message); }
}
