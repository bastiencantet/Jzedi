package com.intellij.util.io;

import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.util.Url;
import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.*;

public final class HttpRequests {
    public static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";
    public static final int CONNECTION_TIMEOUT = Integer.getInteger("idea.connection.timeout", 10000);
    public static final int READ_TIMEOUT = Integer.getInteger("idea.read.timeout", 60000);
    public static final int REDIRECT_LIMIT = Integer.getInteger("idea.redirect.limit", 10);
    public static final int CUSTOM_ERROR_CODE = 451;
    private static final Pattern CHARSET = Pattern.compile("(?i)(?:^|;)\\s*charset\\s*=\\s*[\"']?([a-z0-9._-]+)");
    private HttpRequests() {}

    public interface ConnectionTuner { void tune(URLConnection connection) throws IOException; }
    public interface RequestProcessor<T> { T process(Request request) throws IOException; }
    public interface Request {
        String getURL();
        URLConnection getConnection() throws IOException;
        InputStream getInputStream() throws IOException;
        BufferedReader getReader() throws IOException;
        BufferedReader getReader(ProgressIndicator indicator) throws IOException;
        default File saveToFile(File file, ProgressIndicator indicator) throws IOException {
            return saveToFile(file.toPath(), indicator).toFile();
        }
        Path saveToFile(Path file, ProgressIndicator indicator) throws IOException;
        Path saveToFile(Path file, ProgressIndicator indicator, boolean details) throws IOException;
        byte[] readBytes(ProgressIndicator indicator) throws IOException;
        String readString(ProgressIndicator indicator) throws IOException;
        default String readString() throws IOException { return readString(null); }
        CharSequence readChars(ProgressIndicator indicator) throws IOException;
        String readError() throws IOException;
        default void write(String body) throws IOException { write(body.getBytes(StandardCharsets.UTF_8)); }
        default void write(byte[] body) throws IOException {
            try (var stream = getConnection().getOutputStream()) { stream.write(body); }
        }
    }

    public static class HttpStatusException extends IOException {
        private final int code;
        private final String url;
        public HttpStatusException(String message, int code, String url) {
            super(message);
            this.code = code;
            this.url = url;
        }
        public int getStatusCode() { return code; }
        public String getUrl() { return url; }
        @Override public String toString() { return "HTTP " + code + ": " + getMessage(); }
    }

    public static RequestBuilder request(Url url) { return request(url.toExternalForm()); }
    public static RequestBuilder request(String url) { return new Builder(url, "GET", null); }
    public static RequestBuilder head(String url) { return new Builder(url, "HEAD", null); }
    public static RequestBuilder delete(String url) { return delete(url, null); }
    public static RequestBuilder delete(String url, String type) { return new Builder(url, "DELETE", type); }
    public static RequestBuilder post(String url, String type) { return new Builder(url, "POST", type); }
    public static RequestBuilder put(String url, String type) { return new Builder(url, "PUT", type); }
    public static RequestBuilder patch(String url, String type) {
        return post(url, type).tuner(connection -> connection.setRequestProperty("X-HTTP-Method-Override", "PATCH"));
    }
    public static RequestBuilder requestWithRange(String url, String range) {
        return request(url).tuner(connection -> connection.setRequestProperty("Range", "bytes=" + range));
    }
    public static String createErrorMessage(IOException failure, Request request, boolean detail) {
        if (detail && request != null) {
            try {
                String text = request.readError();
                if (text != null && !text.isBlank()) return failure.getMessage() + ": " + text;
            } catch (IOException ignored) { }
        }
        return Objects.toString(failure.getMessage(), failure.toString());
    }

    private static final class Builder extends RequestBuilder {
        final String url, method, contentType;
        int connect = CONNECTION_TIMEOUT, read = READ_TIMEOUT, limit = REDIRECT_LIMIT;
        boolean redirects = true, gzip = true, https, proxy = true, errors, fail = true;
        String agent, accept;
        ConnectionTuner tuner;
        HostnameVerifier verifier;
        Builder(String url, String method, String type) { this.url = url; this.method = method; contentType = type; }
        @Override public RequestBuilder connectTimeout(int value) { connect = value; return this; }
        @Override public RequestBuilder readTimeout(int value) { read = value; return this; }
        @Override public RequestBuilder followRedirects(boolean value) { redirects = value; return this; }
        @Override public RequestBuilder redirectLimit(int value) { limit = value; return this; }
        @Override public RequestBuilder gzip(boolean value) { gzip = value; return this; }
        @Override public RequestBuilder forceHttps(boolean value) { https = value; return this; }
        @Override public RequestBuilder useProxy(boolean value) { proxy = value; return this; }
        @Override public RequestBuilder hostNameVerifier(HostnameVerifier value) { verifier = value; return this; }
        @Override public RequestBuilder userAgent(String value) { agent = value; return this; }
        @Override public RequestBuilder productNameAsUserAgent() { return userAgent(ApplicationInfo.getInstance().getFullApplicationName()); }
        @Override public RequestBuilder accept(String value) { accept = value; return this; }
        @Override public RequestBuilder tuner(ConnectionTuner value) { tuner = value; return this; }
        @Override public RequestBuilder isReadResponseOnError(boolean value) { errors = value; return this; }
        @Override public RequestBuilder throwStatusCodeException(boolean value) { fail = value; return this; }
        @Override public <T> T connect(RequestProcessor<T> processor) throws IOException {
            ProgressManager.checkCanceled();
            try (var exchange = new Exchange(this)) { return processor.process(exchange); }
        }
    }

    private static void check(ProgressIndicator indicator) {
        ProgressManager.checkCanceled();
        if (indicator != null) indicator.checkCanceled();
    }

    private static final class Exchange implements Request, Closeable {
        final Builder options;
        URL url;
        HttpURLConnection connection;
        InputStream input;
        BufferedReader reader;
        boolean responded, closed;
        Exchange(Builder options) throws IOException {
            this.options = options;
            url = new URL(options.https ? options.url.replaceFirst("(?i)^http:", "https:") : options.url);
        }
        @Override public String getURL() { return url.toExternalForm(); }

        private HttpURLConnection open() throws IOException {
            if (closed) throw new IOException("Request closed");
            if (connection != null) return connection;
            if (!url.getProtocol().equals("http") && !url.getProtocol().equals("https"))
                throw new MalformedURLException("Expected HTTP or HTTPS");
            var c = (HttpURLConnection) (options.proxy ? url.openConnection() : url.openConnection(Proxy.NO_PROXY));
            connection = c;
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(options.connect);
            c.setReadTimeout(options.read);
            c.setRequestMethod(options.method);
            if (options.contentType != null || options.method.equals("POST") || options.method.equals("PUT")) c.setDoOutput(true);
            if (options.contentType != null) c.setRequestProperty("Content-Type", options.contentType);
            if (options.gzip) c.setRequestProperty("Accept-Encoding", "gzip");
            if (options.agent != null) c.setRequestProperty("User-Agent", options.agent);
            if (options.accept != null) c.setRequestProperty("Accept", options.accept);
            if (options.verifier != null && c instanceof HttpsURLConnection tls) tls.setHostnameVerifier(options.verifier);
            if (options.tuner != null) options.tuner.tune(c);
            return c;
        }
        @Override public HttpURLConnection getConnection() throws IOException {
            return open().getDoOutput() ? connection : response();
        }
        @Override public void write(byte[] body) throws IOException {
            Request.super.write(body);
            response();
        }
        private HttpURLConnection response() throws IOException {
            for (int count = 0; ; count++) {
                ProgressManager.checkCanceled();
                var c = open();
                if (responded) return c;
                int status = c.getResponseCode();
                String location = c.getHeaderField("Location");
                if (options.redirects && location != null && (status == 301 || status == 302 || status == 303
                        || status == 307 || status == 308) && (c.getRequestMethod().equals("GET") || c.getRequestMethod().equals("HEAD"))) {
                    if (count >= options.limit) throw new ProtocolException("HTTP redirect limit exceeded");
                    URL next = new URL(url, location);
                    if (url.getProtocol().equals("https") && !next.getProtocol().equals("https"))
                        throw new ProtocolException("Insecure HTTP redirect");
                    if (options.tuner != null && (!url.getProtocol().equals(next.getProtocol())
                            || !url.getHost().equalsIgnoreCase(next.getHost()) || url.getPort() != next.getPort()))
                        throw new ProtocolException("Refusing to forward custom headers across origins");
                    c.disconnect();
                    connection = null;
                    url = next;
                    continue;
                }
                responded = true;
                if (status >= 400 && options.fail) {
                    String detail = options.errors ? readError() : null;
                    throw new HttpStatusException(detail == null || detail.isBlank() ? c.getResponseMessage() : detail, status, getURL());
                }
                return c;
            }
        }
        private Charset charset() {
            var match = CHARSET.matcher(Objects.toString(connection.getContentType(), ""));
            if (match.find()) try { return Charset.forName(match.group(1)); } catch (IllegalArgumentException ignored) { }
            return StandardCharsets.UTF_8;
        }
        private InputStream decode(InputStream raw) throws IOException {
            if (raw == null) return InputStream.nullInputStream();
            if (options.gzip && "gzip".equalsIgnoreCase(connection.getContentEncoding())) {
                try { return new GZIPInputStream(raw); }
                catch (IOException error) { raw.close(); throw error; }
            }
            return raw;
        }
        @Override public String readError() throws IOException {
            var c = open();
            c.getResponseCode();
            try (var stream = decode(c.getErrorStream())) { return new String(stream.readNBytes(65536), charset()); }
        }
        @Override public InputStream getInputStream() throws IOException {
            if (input == null) {
                var c = response();
                input = decode(c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream());
            }
            return input;
        }
        @Override public BufferedReader getReader() throws IOException { return getReader(null); }
        @Override public BufferedReader getReader(ProgressIndicator indicator) throws IOException {
            check(indicator);
            if (reader == null) {
                var stream = new FilterInputStream(getInputStream()) {
                    @Override public int read(byte[] b, int offset, int length) throws IOException {
                        check(indicator);
                        return super.read(b, offset, length);
                    }
                };
                reader = new BufferedReader(new InputStreamReader(stream, charset()));
            }
            return reader;
        }
        private void copy(OutputStream out, ProgressIndicator indicator, boolean details, long limit) throws IOException {
            check(indicator);
            var stream = getInputStream();
            long size = connection.getContentEncoding() == null ? connection.getContentLengthLong() : -1;
            byte[] buffer = new byte[16384];
            long total = 0;
            while (true) {
                check(indicator);
                int n = stream.read(buffer);
                if (n < 0) break;
                total += n;
                if (total > limit) throw new IOException("HTTP response exceeds memory limit");
                out.write(buffer, 0, n);
                if (indicator != null) {
                    if (size > 0) indicator.setFraction(Math.min(1.0, (double) total / size));
                    if (details) indicator.setText2(total + " bytes");
                }
            }
            if (size > total && !options.method.equals("HEAD") && connection.getResponseCode() != 304)
                throw new EOFException("Incomplete HTTP response");
            check(indicator);
        }
        @Override public Path saveToFile(Path file, ProgressIndicator indicator) throws IOException {
            return saveToFile(file, indicator, false);
        }
        @Override public Path saveToFile(Path file, ProgressIndicator indicator, boolean details) throws IOException {
            check(indicator);
            Path parent = Files.createDirectories(file.toAbsolutePath().getParent());
            Path temp = Files.createTempFile(parent, ".download-", ".tmp");
            try {
                try (var out = Files.newOutputStream(temp)) { copy(out, indicator, details, Long.MAX_VALUE); }
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                return file;
            } finally { Files.deleteIfExists(temp); }
        }
        @Override public byte[] readBytes(ProgressIndicator indicator) throws IOException {
            var output = new ByteArrayOutputStream();
            copy(output, indicator, false, 32L << 20);
            return output.toByteArray();
        }
        @Override public String readString(ProgressIndicator indicator) throws IOException {
            return new String(readBytes(indicator), charset());
        }
        @Override public CharSequence readChars(ProgressIndicator indicator) throws IOException { return readString(indicator); }
        @Override public void close() throws IOException {
            closed = true;
            try {
                if (reader != null) reader.close();
                else if (input != null) input.close();
            } finally { if (connection != null) connection.disconnect(); }
        }
    }
}
