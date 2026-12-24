package com.ownercraft.plugin;

import com.ownercraft.shared.MiniJson;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small owner-gated HTTP API. Every request must carry the owner key.
 * Requests without the key, or with a wrong key, get HTTP 403 and the
 * message "You cannot use it here.".
 */
public final class OwnerHttpServer {
    public static final String KEY_HEADER = "X-Owner-Key";
    public static final String BLOCKED_MESSAGE = "You cannot use it here.";
    private static final String API_VERSION = "1.0";
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final int MAX_PLAYER_NAME = 32;

    private final HttpServer server;
    private final ExecutorService executor;
    private final byte[] ownerKeyHash;
    private final String serverName;
    private final String bindAddress;
    private final int port;
    private final HackExecutor hacks;

    public OwnerHttpServer(String bindAddress, int port, String ownerKey, String serverName, HackExecutor hacks) throws IOException {
        if (ownerKey == null || ownerKey.isEmpty()) {
            throw new IllegalArgumentException("ownerKey is required");
        }
        if (hacks == null) {
            throw new IllegalArgumentException("hacks is required");
        }
        this.bindAddress = bindAddress;
        this.ownerKeyHash = sha256(ownerKey.getBytes(StandardCharsets.UTF_8));
        this.serverName = serverName == null || serverName.isEmpty() ? "Owner Server" : serverName;
        this.hacks = hacks;

        InetSocketAddress socket = bindAddress.isEmpty()
                ? new InetSocketAddress(port)
                : new InetSocketAddress(bindAddress, port);
        this.server = HttpServer.create(socket, 0);
        this.port = server.getAddress().getPort();
        this.executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "OwnerCraftMenu-http");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    public int getPort() {
        return port;
    }

    public String getBindAddress() {
        return bindAddress;
    }

    private void handle(HttpExchange exchange) {
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (!"/api/v1/verify".equals(path) && !"/api/v1/action".equals(path)) {
                sendJson(exchange, 404, error("Not found. Use /api/v1/verify or /api/v1/action."));
                return;
            }
            if (!"/api/v1/verify".equals(path) && !"POST".equalsIgnoreCase(method)) {
                sendJson(exchange, 405, error("Method not allowed."));
                return;
            }
            if ("/api/v1/verify".equals(path) && !"GET".equalsIgnoreCase(method)) {
                sendJson(exchange, 405, error("Method not allowed."));
                return;
            }

            String key = exchange.getRequestHeaders().getFirst(KEY_HEADER);
            if (!isOwner(key)) {
                sendJson(exchange, 403, error(BLOCKED_MESSAGE));
                return;
            }

            if ("/api/v1/verify".equals(path)) {
                handleVerify(exchange);
            } else {
                handleAction(exchange);
            }
        } catch (RuntimeException e) {
            try {
                sendJson(exchange, 500, error("The action failed on the server."));
            } catch (IOException ignored) {
                // Client is gone.
            }
        } finally {
            exchange.close();
        }
    }

    private void handleVerify(HttpExchange exchange) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", Boolean.TRUE);
        body.put("owner", Boolean.TRUE);
        body.put("server", serverName);
        body.put("version", API_VERSION);
        List<String> players = hacks.onlinePlayers();
        body.put("players", players == null ? Collections.<String>emptyList() : players);
        sendJson(exchange, 200, body);
    }

    private void handleAction(HttpExchange exchange) throws IOException {
        String bodyText;
        try {
            bodyText = readBody(exchange.getRequestBody());
        } catch (IOException e) {
            sendJson(exchange, 413, error("The request is too large."));
            return;
        }

        Map<String, Object> request;
        try {
            request = MiniJson.parseObject(bodyText);
        } catch (RuntimeException e) {
            sendJson(exchange, 400, error("The request must be a JSON object."));
            return;
        }

        Object actionValue = request.get("action");
        if (!(actionValue instanceof String) || ((String) actionValue).isEmpty()) {
            sendJson(exchange, 400, error("Missing action."));
            return;
        }
        String action = ((String) actionValue).toLowerCase(java.util.Locale.ROOT);

        Map<String, Object> params = new LinkedHashMap<>(request);
        params.remove("action");

        Object playerValue = params.remove("player");
        if (!(playerValue instanceof String) || ((String) playerValue).isEmpty()) {
            sendJson(exchange, 400, error("Missing target player."));
            return;
        }
        String playerName = ((String) playerValue).trim();
        if (playerName.isEmpty() || playerName.length() > MAX_PLAYER_NAME) {
            sendJson(exchange, 400, error("That player name is not valid."));
            return;
        }

        if (!isKnownAction(action)) {
            sendJson(exchange, 400, error("Unknown action: " + action));
            return;
        }

        String validationError = validateParams(action, params);
        if (validationError != null) {
            sendJson(exchange, 400, error(validationError));
            return;
        }

        HackExecutor.Result result = hacks.execute(action, playerName, params);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", result.ok);
        body.put("message", result.message);
        body.put("action", action);
        body.put("player", playerName);
        sendJson(exchange, result.ok ? 200 : 422, body);
    }

    private static String validateParams(String action, Map<String, Object> params) {
        switch (action) {
            case "fly":
            case "jump":
            case "night_vision":
            case "haste":
            case "strength":
            case "regen":
                if (!(params.get("enabled") instanceof Boolean)) {
                    return "This action needs an enabled true/false value.";
                }
                return null;
            case "speed":
                if (!(params.get("level") instanceof Long)) {
                    return "Speed needs a level from 1 to 5.";
                }
                long level = (Long) params.get("level");
                if (level < 1 || level > 5) {
                    return "Speed needs a level from 1 to 5.";
                }
                return null;
            case "heal":
            case "reset":
                return null;
            case "give":
                if (!(params.get("value") instanceof String)) {
                    return "Item drop needs a value.";
                }
                return null;
            case "time":
                if (!(params.get("value") instanceof String)) {
                    return "Time needs a value.";
                }
                return null;
            case "weather":
                if (!(params.get("value") instanceof String)) {
                    return "Weather needs a value.";
                }
                return null;
            default:
                return "Unknown action.";
        }
    }

    private static boolean isKnownAction(String action) {
        switch (action) {
            case "fly":
            case "jump":
            case "night_vision":
            case "haste":
            case "strength":
            case "regen":
            case "speed":
            case "heal":
            case "reset":
            case "give":
            case "time":
            case "weather":
                return true;
            default:
                return false;
        }
    }

    private boolean isOwner(String suppliedKey) {
        if (suppliedKey == null || suppliedKey.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(ownerKeyHash, sha256(suppliedKey.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String readBody(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int total = 0;
        try (InputStream in = stream) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) {
                    throw new IOException("Request body too large");
                }
                out.write(buffer, 0, read);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", Boolean.FALSE);
        body.put("error", message == null ? "Request failed." : message);
        return body;
    }

    private static void sendJson(HttpExchange exchange, int status, Map<String, Object> body) throws IOException {
        byte[] bytes = MiniJson.stringify(body).getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-OwnerCraft", "OwnerCraftMenu");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
