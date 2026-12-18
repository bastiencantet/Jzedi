package com.intellij.util.io;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.file.Path;
import javax.net.ssl.HostnameVerifier;

public abstract class RequestBuilder {
    public abstract RequestBuilder connectTimeout(int millis);
    public abstract RequestBuilder readTimeout(int millis);
    public abstract RequestBuilder followRedirects(boolean enabled);
    public abstract RequestBuilder redirectLimit(int count);
    public abstract RequestBuilder gzip(boolean enabled);
    public abstract RequestBuilder forceHttps(boolean enabled);
    public abstract RequestBuilder useProxy(boolean enabled);
    public abstract RequestBuilder hostNameVerifier(HostnameVerifier verifier);
    public abstract RequestBuilder userAgent(String value);
    public abstract RequestBuilder productNameAsUserAgent();
    public abstract RequestBuilder accept(String value);
    public abstract RequestBuilder tuner(HttpRequests.ConnectionTuner tuner);
    public abstract RequestBuilder isReadResponseOnError(boolean enabled);
    public abstract RequestBuilder throwStatusCodeException(boolean enabled);
    public abstract <T> T connect(HttpRequests.RequestProcessor<T> processor) throws IOException;
    public int tryConnect() throws IOException {
        return connect(request -> ((HttpURLConnection) request.getConnection()).getResponseCode());
    }
    public <T> T connect(HttpRequests.RequestProcessor<T> processor, T fallback, Logger log) {
        try { return connect(processor); }
        catch (IOException failure) {
            if (log != null) log.warn(failure);
            return fallback;
        }
    }
    public void saveToFile(File file, ProgressIndicator indicator) throws IOException { saveToFile(file.toPath(), indicator); }
    public void saveToFile(Path file, ProgressIndicator indicator) throws IOException { saveToFile(file, indicator, false); }
    public void saveToFile(Path file, ProgressIndicator indicator, boolean details) throws IOException {
        connect(request -> request.saveToFile(file, indicator, details));
    }
    public byte[] readBytes(ProgressIndicator indicator) throws IOException { return connect(request -> request.readBytes(indicator)); }
    public String readString(ProgressIndicator indicator) throws IOException { return connect(request -> request.readString(indicator)); }
    public String readString() throws IOException { return readString(null); }
    public CharSequence readChars(ProgressIndicator indicator) throws IOException { return connect(request -> request.readChars(indicator)); }
    public CharSequence readChars() throws IOException { return readChars(null); }
    public void write(String body) throws IOException { connect(request -> { request.write(body); return null; }); }
    public void write(byte[] body) throws IOException { connect(request -> { request.write(body); return null; }); }
}
