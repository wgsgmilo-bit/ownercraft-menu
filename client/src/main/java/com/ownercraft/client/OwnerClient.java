package com.ownercraft.client;

import com.ownercraft.shared.MiniJson;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLException;

/**
 * Talks to the OwnerCraft plugin. Works on Android and on a normal JVM.
 */
public final class OwnerClient {
    public static final String KEY_HEADER = "X-Owner-Key";
    public static final String BLOCKED_MESSAGE = "You cannot use it here.";
    public static final int DEFAULT_HTTP_PORT = 8765;
    public static final int DEFAULT_HTTPS_PORT = 443;

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    public static final class Result {
        public final boolean transportOk;
        public final int httpStatus;
        public final Map<String, Object> body;
        public final String transportError;

        private Result(boolean transportOk, int httpStatus, Map<String, Object> body, String transportError) {
            this.transportOk = transportOk;
            this.httpStatus = httpStatus;
            this.body = body;
            this.transportError = transportError;
        }

        static Result transportFailure(String message) {
            return new Result(false, 0, null, message);
        }

        public boolean ok() {
            return transportOk
                    && httpStatus >= 200
                    && httpStatus < 300
                    && body != null
                    && Boolean.TRUE.equals(body.get("ok"));
        }

        public boolean unauthorized() {
            return transportOk && (httpStatus == 401 || httpStatus == 403);
        }

        public boolean ownerVerified() {
            return body != null && Boolean.TRUE.equals(body.get("owner"));
        }

        public String serverName() {
            if (body != null && body.get("server") instanceof String) {
                return (String) body.get("server");
            }
            return null;
        }

        public String message() {
            if (ok() && body.get("message") instanceof String) {
                return (String) body.get("message");
            }
            return null;
        }

        public String errorMessage() {
            if (!transportOk) {
                return transportError != null && !transportError.isEmpty()
                        ? transportError
                        : "Could not connect to the server or world.";
            }
            if (body != null && body.get("error") instanceof String) {
                return (String) body.get("error");
            }
            if (httpStatus >= 400) {
                return "The server returned HTTP " + httpStatus + ".";
            }
            return "The server did not confirm ownership.";
        }

        public List<String> players() {
            List<String> names = new ArrayList<>();
            if (body != null && body.get("players") instanceof List<?>) {
                for (Object item : (List<?>) body.get("players")) {
                    if (item instanceof String && !((String) item).isEmpty()) {
                        names.add((String) item);
                    }
                }
            }
            return names;
        }
    }

    public Result verify(String address, String ownerKey) {
        return request(address, "GET", "/api/v1/verify", ownerKey, null);
    }

    public Result action(String address, String ownerKey, Map<String, Object> params) {
        Map<String, Object> safeParams = params == null ? Collections.<String, Object>emptyMap() : params;
        return request(address, "POST", "/api/v1/action", ownerKey, safeParams);
    }

    private Result request(String address, String method, String path, String ownerKey, Map<String, Object> params) {
        String base;
        try {
            base = normalizeBaseUrl(address);
        } catch (IllegalArgumentException e) {
            return Result.transportFailure(e.getMessage());
        }

        HttpURLConnection connection = null;
        try {
            URL url = new URL(base + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "OwnerCraftMenu/1.1");
            connection.setRequestProperty(KEY_HEADER, ownerKey == null ? "" : ownerKey);

            if ("POST".equals(method)) {
                byte[] payload = MiniJson.stringify(params == null ? Collections.emptyMap() : params)
                        .getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload);
                }
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String text = stream == null ? "" : readLimited(stream);
            Map<String, Object> body = null;
            if (!text.isEmpty()) {
                try {
                    body = MiniJson.parseObject(text);
                } catch (RuntimeException ignored) {
                    body = null;
                }
            }
            return new Result(true, status, body, null);
        } catch (SocketTimeoutException e) {
            return Result.transportFailure("The server did not answer in time.");
        } catch (ConnectException e) {
            return Result.transportFailure("No OwnerCraft server answered there.");
        } catch (UnknownHostException e) {
            return Result.transportFailure("That address could not be found.");
        } catch (SSLException e) {
            return Result.transportFailure("The secure connection failed. Check the address and certificate.");
        } catch (IOException e) {
            return Result.transportFailure("Could not connect to the server or world.");
        } catch (RuntimeException e) {
            return Result.transportFailure("The server sent an answer that could not be read.");
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readLimited(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        try (InputStream in = stream) {
            while (total < MAX_RESPONSE_BYTES) {
                int wanted = Math.min(buffer.length, MAX_RESPONSE_BYTES - total);
                int read = in.read(buffer, 0, wanted);
                if (read == -1) {
                    break;
                }
                out.write(buffer, 0, read);
                total += read;
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Accepts "host", "host:port", "http://host", or "https://host:port".
     * A missing port becomes 8765 for http and 443 for https.
     */
    public static String normalizeBaseUrl(String input) {
        String text = input == null ? "" : input.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Enter the server or world address.");
        }
        if (!text.contains("://")) {
            text = "http://" + text;
        }
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("That address is not valid.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("Use an http or https address.");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Do not put a user name in the address.");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("That address is not valid.");
        }
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        int port = uri.getPort();
        if (port == -1) {
            port = scheme.equals("https") ? DEFAULT_HTTPS_PORT : DEFAULT_HTTP_PORT;
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("The port must be between 1 and 65535.");
        }
        return scheme + "://" + host + ":" + port;
    }
}
