package com.ownercraft.plugin;

import com.ownercraft.shared.MiniJson;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Owner-gated HTTP API. No action runs without the exact owner key.
 */
public final class OwnerHttpServer {
    public static final int MAX_BODY_BYTES = 4096;
    private static final String BLOCKED_MESSAGE = "You cannot use it here.";

    private final String bindAddress;
    private final int requestedPort;
    private final String ownerKey;
    private final String serverName;
    private final HackExecutor executor;
    private final ExecutorService pool;

    private HttpServer server;

    public OwnerHttpServer(String bindAddress, int port, String ownerKey, String serverName, HackExecutor executor) {
        if (ownerKey == null || ownerKey.isEmpty()) {
            throw new IllegalArgumentException("An owner key is required.");
        }
        if (executor == null) {
            throw new IllegalArgumentException("An executor is required.");
        }
        this.bindAddress = bindAddress == null || bindAddress.trim().isEmpty() ? "0.0.0.0" : bindAddress.trim();
        this.requestedPort = port;
        this.ownerKey = ownerKey;
        this.serverName = serverName == null || serverName.trim().isEmpty() ? "My World" : serverName.trim();
        this.executor = executor;
        ThreadFactory threads = runnable -> {
            Thread thread = new Thread(runnable, "OwnerCraft-HTTP");
            thread.setDaemon(true);
            return thread;
        };
        this.pool = Executors.newFixedThreadPool(2, threads);
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        HttpServer created = HttpServer.create(new InetSocketAddress(bindAddress, requestedPort), 0);
        created.createContext("/", new Handler());
        created.setExecutor(pool);
        created.start();
        server = created;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        pool.shutdownNow();
    }

    public synchronized int getPort() {
        return server != null ? server.getAddress().getPort() : requestedPort;
    }

    private final class Handler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                route(exchange);
            } catch (Exception e) {
                try {
                    send(exchange, 500, error("The server could not complete the request."));
                } catch (Exception ignored) {
                    // The response may already be closed.
                }
            } finally {
                exchange.close();
            }
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        if ("/api/v1/health".equals(path)) {
            if (!"GET".equals(method)) {
                send(exchange, 405, error("Use GET."));
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("service", "OwnerCraftMenu");
            body.put("api", 1);
            send(exchange, 200, body);
            return;
        }

        if ("/api/v1/verify".equals(path)) {
            if (!"GET".equals(method)) {
                send(exchange, 405, error("Use GET."));
                return;
            }
            if (!authorized(exchange)) {
                send(exchange, 403, error(BLOCKED_MESSAGE));
                return;
            }
            List<String> players;
            try {
                players = executor.onlinePlayers();
            } catch (RuntimeException e) {
                send(exchange, 500, error("The server could not list players."));
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("owner", true);
            body.put("server", serverName);
            body.put("api", 1);
            body.put("players", players == null ? Collections.<String>emptyList() : players);
            send(exchange, 200, body);
            return;
        }

        if ("/api/v1/action".equals(path)) {
            if (!"POST".equals(method)) {
                send(exchange, 405, error("Use POST."));
                return;
            }
            if (!authorized(exchange)) {
                send(exchange, 403, error(BLOCKED_MESSAGE));
                return;
            }
            byte[] raw = readBody(exchange);
            if (raw == null) {
                send(exchange, 413, error("Request body is too large."));
                return;
            }
            Map<String, Object> params;
            try {
                params = MiniJson.parseObject(new String(raw, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                send(exchange, 400, error("Request body must be a JSON object."));
                return;
            }
            String action = stringParam(params, "action", 40);
            if (action == null) {
                send(exchange, 400, error("Missing action."));
                return;
            }
            String player = stringParam(params, "player", 32);
            if (player == null) {
                send(exchange, 400, error("Missing target player."));
                return;
            }
            params.put("action", action);
            params.put("player", player);

            HackExecutor.Result result;
            try {
                result = executor.execute(action, params);
            } catch (RuntimeException e) {
                send(exchange, 500, error("The server could not run that action."));
                return;
            }
            if (result == null) {
                send(exchange, 500, error("The server returned no result."));
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", result.ok);
            if (result.ok) {
                body.put("message", result.message == null ? "Done." : result.message);
            } else {
                body.put("error", result.message == null ? "The action failed." : result.message);
            }
            send(exchange, result.ok ? 200 : 400, body);
            return;
        }

        send(exchange, 404, error("Not found."));
    }

    private boolean authorized(HttpExchange exchange) {
        String supplied = exchange.getRequestHeaders().getFirst("X-Owner-Key");
        if (supplied == null) {
            return false;
        }
        byte[] expectedBytes = ownerKey.getBytes(StandardCharsets.UTF_8);
        byte[] suppliedBytes = supplied.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, suppliedBytes);
    }

    private static String stringParam(Map<String, Object> params, String key, int maxLength) {
        Object value = params.get(key);
        if (!(value instanceof String)) {
            return null;
        }
        String text = ((String) value).trim();
        if (text.isEmpty() || text.length() > maxLength) {
            return null;
        }
        return text;
    }

    private static byte[] readBody(HttpExchange exchange) throws IOException {
        String lengthHeader = exchange.getRequestHeaders().getFirst("Content-Length");
        if (lengthHeader != null) {
            try {
                long length = Long.parseLong(lengthHeader);
                if (length < 0 || length > MAX_BODY_BYTES) {
                    return null;
                }
            } catch (NumberFormatException e) {
                return null;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[512];
        int total = 0;
        try (InputStream in = exchange.getRequestBody()) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) {
                    return null;
                }
                out.write(buffer, 0, read);
            }
        }
        return out.toByteArray();
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("error", message);
        return body;
    }

    private static void send(HttpExchange exchange, int status, Map<String, Object> body) throws IOException {
        byte[] payload = MiniJson.stringify(body).getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }
}
