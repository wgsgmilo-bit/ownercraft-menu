package com.ownercraft.bridge;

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * HTTP bridge between the Android app and a Bedrock Dedicated Server.
 *
 * The app uses the same /api/v1/verify and /api/v1/action endpoints as the
 * Paper plugin. A Bedrock behavior pack polls this bridge (with the same
 * owner key) for commands, runs them with the Bedrock Script API, and posts
 * the result back. If the pack is not connected, every owner request fails
 * closed with the message "You cannot use it here.".
 */
public final class BedrockBridge {
    public static final int MAX_BODY_BYTES = 4096;
    public static final long DEFAULT_PACK_TIMEOUT_MS = 10_000L;
    public static final long DEFAULT_ACTION_TIMEOUT_MS = 6_000L;

    private static final String BLOCKED_MESSAGE = "You cannot use it here.";
    private static final String PACK_OFFLINE_MESSAGE =
            "The Bedrock world is not connected. You cannot use it here.";
    private static final String PACK_TIMEOUT_MESSAGE =
            "The Bedrock world did not answer. You cannot use it here.";

    private final String bindAddress;
    private final int requestedPort;
    private final byte[] ownerKeyHash;
    private final String serverName;
    private final long packTimeoutMs;
    private final long actionTimeoutMs;
    private final ExecutorService pool;
    private final AtomicLong nextId = new AtomicLong(1L);
    private final ConcurrentHashMap<Long, CompletableFuture<Map<String, Object>>> pending =
            new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Map<String, Object>> queue = new ConcurrentLinkedQueue<>();

    private volatile long lastPackSeenMs = 0L;
    private volatile List<String> players = Collections.emptyList();
    private HttpServer server;

    public BedrockBridge(String bindAddress, int port, String ownerKey, String serverName) {
        this(bindAddress, port, ownerKey, serverName, DEFAULT_PACK_TIMEOUT_MS, DEFAULT_ACTION_TIMEOUT_MS);
    }

    public BedrockBridge(String bindAddress, int port, String ownerKey, String serverName,
                         long packTimeoutMs, long actionTimeoutMs) {
        if (ownerKey == null || ownerKey.isEmpty()) {
            throw new IllegalArgumentException("An owner key is required.");
        }
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("The port must be between 1 and 65535.");
        }
        if (packTimeoutMs < 1 || actionTimeoutMs < 1) {
            throw new IllegalArgumentException("Timeouts must be positive.");
        }
        this.bindAddress = bindAddress == null || bindAddress.trim().isEmpty()
                ? "0.0.0.0" : bindAddress.trim();
        this.requestedPort = port;
        this.ownerKeyHash = sha256(ownerKey.getBytes(StandardCharsets.UTF_8));
        this.serverName = serverName == null || serverName.trim().isEmpty()
                ? "My Bedrock World" : serverName.trim();
        this.packTimeoutMs = packTimeoutMs;
        this.actionTimeoutMs = actionTimeoutMs;
        ThreadFactory threads = runnable -> {
            Thread thread = new Thread(runnable, "OwnerCraft-Bedrock-HTTP");
            thread.setDaemon(true);
            return thread;
        };
        this.pool = Executors.newFixedThreadPool(4, threads);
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
        IllegalStateException stopped = new IllegalStateException("The bridge stopped.");
        for (CompletableFuture<Map<String, Object>> future : pending.values()) {
            future.completeExceptionally(stopped);
        }
        pending.clear();
        queue.clear();
        pool.shutdownNow();
    }

    public synchronized int getPort() {
        return server != null ? server.getAddress().getPort() : requestedPort;
    }

    public boolean packConnected() {
        long seen = lastPackSeenMs;
        return seen > 0L && (System.currentTimeMillis() - seen) <= packTimeoutMs;
    }

    private final class Handler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                route(exchange);
            } catch (Exception e) {
                try {
                    send(exchange, 500, error("The bridge could not complete the request."));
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
            body.put("mode", "bedrock");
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
            if (!packConnected()) {
                send(exchange, 403, error(PACK_OFFLINE_MESSAGE));
                return;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("owner", true);
            body.put("server", serverName);
            body.put("api", 1);
            body.put("mode", "bedrock");
            body.put("players", players);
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
            handleAction(exchange);
            return;
        }

        if ("/api/v1/bedrock/poll".equals(path)) {
            if (!"POST".equals(method)) {
                send(exchange, 405, error("Use POST."));
                return;
            }
            if (!authorized(exchange)) {
                send(exchange, 403, error(BLOCKED_MESSAGE));
                return;
            }
            handlePoll(exchange);
            return;
        }

        if ("/api/v1/bedrock/result".equals(path)) {
            if (!"POST".equals(method)) {
                send(exchange, 405, error("Use POST."));
                return;
            }
            if (!authorized(exchange)) {
                send(exchange, 403, error(BLOCKED_MESSAGE));
                return;
            }
            handleResult(exchange);
            return;
        }

        send(exchange, 404, error("Not found."));
    }

    private void handleAction(HttpExchange exchange) throws IOException {
        Map<String, Object> params = readJsonObject(exchange);
        if (params == null) {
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
        if (!packConnected()) {
            send(exchange, 403, error(PACK_OFFLINE_MESSAGE));
            return;
        }

        long id = nextId.getAndIncrement();
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("id", id);
        command.put("action", action.toLowerCase(Locale.ROOT));
        command.put("player", player);
        Object enabled = params.get("enabled");
        if (enabled instanceof Boolean) {
            command.put("enabled", enabled);
        }
        Object level = params.get("level");
        if (level instanceof Number) {
            command.put("level", level);
        }
        Object value = params.get("value");
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (!text.isEmpty() && text.length() <= 40) {
                command.put("value", text);
            }
        }

        CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
        pending.put(id, future);
        queue.add(command);

        Map<String, Object> result;
        try {
            result = future.get(actionTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pending.remove(id);
            queue.removeIf(queued -> idEquals(queued.get("id"), id));
            send(exchange, 403, error(PACK_TIMEOUT_MESSAGE));
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pending.remove(id);
            queue.removeIf(queued -> idEquals(queued.get("id"), id));
            send(exchange, 500, error("The bridge was interrupted."));
            return;
        } catch (ExecutionException e) {
            pending.remove(id);
            send(exchange, 500, error("The bridge could not run that action."));
            return;
        }

        if (Boolean.TRUE.equals(result.get("ok"))) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("ok", true);
            body.put("message", result.get("message") instanceof String ? result.get("message") : "Done.");
            body.put("action", action.toLowerCase(Locale.ROOT));
            body.put("player", player);
            send(exchange, 200, body);
        } else {
            String message = result.get("message") instanceof String
                    ? (String) result.get("message") : "The action failed.";
            send(exchange, 400, error(message));
        }
    }

    private void handlePoll(HttpExchange exchange) throws IOException {
        Map<String, Object> body = readJsonObject(exchange);
        if (body == null) {
            return;
        }
        Object playersValue = body.get("players");
        if (playersValue != null && !(playersValue instanceof List<?>)) {
            send(exchange, 400, error("players must be a list."));
            return;
        }
        List<String> names = new ArrayList<>();
        if (playersValue instanceof List<?>) {
            for (Object item : (List<?>) playersValue) {
                if (item instanceof String) {
                    String name = ((String) item).trim();
                    if (!name.isEmpty() && name.length() <= 32 && !names.contains(name)) {
                        names.add(name);
                        if (names.size() >= 100) {
                            break;
                        }
                    }
                }
            }
        }
        lastPackSeenMs = System.currentTimeMillis();
        players = Collections.unmodifiableList(names);

        List<Map<String, Object>> commands = new ArrayList<>();
        Map<String, Object> command;
        while ((command = queue.poll()) != null) {
            Object idValue = command.get("id");
            if (idValue instanceof Number && pending.containsKey(((Number) idValue).longValue())) {
                commands.add(command);
            }
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("commands", commands);
        send(exchange, 200, response);
    }

    private void handleResult(HttpExchange exchange) throws IOException {
        Map<String, Object> body = readJsonObject(exchange);
        if (body == null) {
            return;
        }
        Object idValue = body.get("id");
        if (!(idValue instanceof Number)) {
            send(exchange, 400, error("Missing command id."));
            return;
        }
        Object okValue = body.get("ok");
        if (!(okValue instanceof Boolean)) {
            send(exchange, 400, error("Missing ok value."));
            return;
        }
        boolean ok = Boolean.TRUE.equals(okValue);
        String message = "";
        if (body.get("message") instanceof String) {
            message = ((String) body.get("message")).trim();
        }
        if (message.length() > 500) {
            message = message.substring(0, 500);
        }
        if (message.isEmpty()) {
            message = ok ? "Done." : "The action failed.";
        }

        lastPackSeenMs = System.currentTimeMillis();
        long id = ((Number) idValue).longValue();
        CompletableFuture<Map<String, Object>> future = pending.remove(id);
        if (future != null) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", ok);
            result.put("message", message);
            future.complete(result);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        send(exchange, 200, response);
    }

    private boolean authorized(HttpExchange exchange) {
        String supplied = exchange.getRequestHeaders().getFirst("X-Owner-Key");
        if (supplied == null || supplied.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(ownerKeyHash, sha256(supplied.getBytes(StandardCharsets.UTF_8)));
    }

    private Map<String, Object> readJsonObject(HttpExchange exchange) throws IOException {
        byte[] raw = readBody(exchange);
        if (raw == null) {
            send(exchange, 413, error("Request body is too large."));
            return null;
        }
        try {
            return MiniJson.parseObject(new String(raw, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            send(exchange, 400, error("Request body must be a JSON object."));
            return null;
        }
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

    private static boolean idEquals(Object value, long id) {
        return value instanceof Number && ((Number) value).longValue() == id;
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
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
