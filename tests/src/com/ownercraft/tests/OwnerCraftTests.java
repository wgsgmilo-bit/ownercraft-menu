package com.ownercraft.tests;

import com.ownercraft.client.OwnerClient;
import com.ownercraft.plugin.HackExecutor;
import com.ownercraft.plugin.OwnerHttpServer;
import com.ownercraft.shared.MiniJson;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OwnerCraftTests {
    private static final String KEY = "test-owner-key-0123456789abcdef";
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        testJson();
        testAddresses();
        testHttpFlow();
        System.out.println("ALL TESTS PASSED (" + passed + " checks)");
    }

    private static void testJson() {
        String text = "{\"ok\":true,\"server\":\"My \\\"World\\\"\\nLine\",\"players\":[\"Steve\",\"Alex\"],"
                + "\"n\":-12,\"f\":1.5,\"nested\":{\"a\":[true,false,null]}}";
        Map<String, Object> parsed = MiniJson.parseObject(text);
        check(Boolean.TRUE.equals(parsed.get("ok")), "json: boolean");
        check("My \"World\"\nLine".equals(parsed.get("server")), "json: string escapes");
        check(Long.valueOf(-12L).equals(parsed.get("n")), "json: integer");
        check(Double.valueOf(1.5).equals(parsed.get("f")), "json: decimal");
        check(parsed.get("players") instanceof List<?>, "json: array");

        String roundTrip = MiniJson.stringify(parsed);
        Map<String, Object> again = MiniJson.parseObject(roundTrip);
        check(text.equals(MiniJson.stringify(again)) || sameShape(parsed, again), "json: round trip");

        String weird = "tab\there \"quote\" back\\slash\nline\u0001end";
        Map<String, Object> wrapped = new LinkedHashMap<>();
        wrapped.put("v", weird);
        check(weird.equals(MiniJson.parseObject(MiniJson.stringify(wrapped)).get("v")), "json: control escapes");

        expectJsonError("{bad}", "json: rejects bad key");
        expectJsonError("[1,]", "json: rejects trailing comma");
        expectJsonError("{\"a\":01}", "json: rejects leading zero");
        expectJsonError("\"unterminated", "json: rejects open string");
        boolean rejectedArray = false;
        try {
            MiniJson.parseObject("[]");
        } catch (RuntimeException expected) {
            rejectedArray = true;
        }
        check(rejectedArray, "json: parseObject rejects array");
    }

    private static boolean sameShape(Map<String, Object> a, Map<String, Object> b) {
        return MiniJson.stringify(a).equals(MiniJson.stringify(b));
    }

    private static void testAddresses() {
        check("http://192.168.1.20:8765".equals(OwnerClient.normalizeBaseUrl("192.168.1.20")), "address: lan host");
        check("http://play.example.com:8765".equals(OwnerClient.normalizeBaseUrl("play.example.com")), "address: hostname");
        check("http://host:9000".equals(OwnerClient.normalizeBaseUrl("http://host:9000")), "address: explicit port");
        check("https://host:443".equals(OwnerClient.normalizeBaseUrl("https://host")), "address: https default port");
        check("https://host:8443".equals(OwnerClient.normalizeBaseUrl("https://host:8443/some/path")), "address: strips path");
        check("http://[::1]:8765".equals(OwnerClient.normalizeBaseUrl("http://[::1]:8765")), "address: ipv6");
        expectAddressError("", "address: empty");
        expectAddressError("ftp://host", "address: bad scheme");
        expectAddressError("http://user@host", "address: rejects user info");
        expectAddressError("http://host:99999", "address: rejects bad port");
    }

    private static void testHttpFlow() throws Exception {
        FakeExecutor executor = new FakeExecutor();
        OwnerHttpServer server = new OwnerHttpServer("127.0.0.1", 0, KEY, "Test World", executor);
        server.start();
        int port = server.getPort();
        String address = "127.0.0.1:" + port;
        OwnerClient client = new OwnerClient();

        OwnerClient.Result good = client.verify(address, KEY);
        check(good.ok(), "verify: good key is ok");
        check(good.ownerVerified(), "verify: owner is true");
        check("Test World".equals(good.serverName()), "verify: server name");
        check(good.players().equals(Arrays.asList("Steve", "Alex")), "verify: player list");
        check(good.httpStatus == 200, "verify: HTTP 200");

        OwnerClient.Result wrong = client.verify(address, "wrong-key");
        check(wrong.transportOk && wrong.httpStatus == 403, "verify: wrong key gets HTTP 403");
        check(wrong.unauthorized(), "verify: wrong key is unauthorized");
        check(!wrong.ok(), "verify: wrong key is not ok");
        check("You cannot use it here.".equals(wrong.errorMessage()), "verify: exact blocked message");
        check(executor.calls.isEmpty(), "verify: wrong key runs no action");

        OwnerClient.Result missing = client.verify(address, "");
        check(missing.unauthorized() && "You cannot use it here.".equals(missing.errorMessage()), "verify: empty key blocked");

        Map<String, Object> fly = new LinkedHashMap<>();
        fly.put("action", "fly");
        fly.put("player", "Steve");
        fly.put("enabled", true);

        OwnerClient.Result actionWrong = client.action(address, "wrong-key", fly);
        check(actionWrong.unauthorized(), "action: wrong key is unauthorized");
        check("You cannot use it here.".equals(actionWrong.errorMessage()), "action: wrong key gets exact message");
        check(executor.calls.isEmpty(), "action: wrong key executes nothing");

        OwnerClient.Result actionGood = client.action(address, KEY, fly);
        check(actionGood.ok(), "action: good key is ok");
        check("Ran fly for Steve".equals(actionGood.message()), "action: message is passed through");
        check(executor.calls.equals(Collections.singletonList("fly:Steve")), "action: executor was called once");

        Map<String, Object> rejected = new LinkedHashMap<>();
        rejected.put("action", "reject");
        rejected.put("player", "Steve");
        OwnerClient.Result rejectedResult = client.action(address, KEY, rejected);
        check(rejectedResult.transportOk && rejectedResult.httpStatus == 400, "action: rejected action gets HTTP 400");
        check(!rejectedResult.unauthorized(), "action: rejected action is not an auth error");
        check("Unknown action.".equals(rejectedResult.errorMessage()), "action: rejected message");

        Map<String, Object> boom = new LinkedHashMap<>();
        boom.put("action", "throw");
        boom.put("player", "Steve");
        OwnerClient.Result boomResult = client.action(address, KEY, boom);
        check(boomResult.httpStatus == 500, "action: executor crash gets HTTP 500");
        check(!boomResult.ok() && !boomResult.unauthorized(), "action: executor crash does not unlock anything");

        Response health = raw(port, "GET", "/api/v1/health", null, null);
        check(health.status == 200 && health.body.contains("OwnerCraftMenu"), "http: health is public");
        check(!health.body.contains("Test World") && !health.body.contains(KEY), "http: health leaks no name or key");
        Response noKey = raw(port, "GET", "/api/v1/verify", null, null);
        check(noKey.status == 403 && noKey.body.contains("You cannot use it here."), "http: no header gets blocked");
        Response wrongMethod = raw(port, "POST", "/api/v1/verify", KEY, "{}");
        check(wrongMethod.status == 405, "http: verify rejects POST");
        Response unknown = raw(port, "GET", "/api/v1/nope", KEY, null);
        check(unknown.status == 404, "http: unknown path is 404");

        Response badJson = raw(port, "POST", "/api/v1/action", KEY, "{not json");
        check(badJson.status == 400, "http: bad JSON is 400");
        Response noAction = raw(port, "POST", "/api/v1/action", KEY, "{\"player\":\"Steve\"}");
        check(noAction.status == 400, "http: missing action is 400");
        Response noPlayer = raw(port, "POST", "/api/v1/action", KEY, "{\"action\":\"fly\"}");
        check(noPlayer.status == 400, "http: missing player is 400");
        StringBuilder huge = new StringBuilder("{\"action\":\"fly\",\"player\":\"Steve\",\"pad\":\"");
        for (int i = 0; i < 5000; i++) {
            huge.append('a');
        }
        huge.append("\"}");
        Response tooBig = raw(port, "POST", "/api/v1/action", KEY, huge.toString());
        check(tooBig.status == 413, "http: oversized body is 413");
        check(executor.calls.size() == 1, "http: invalid requests execute nothing");

        server.stop();

        OwnerClient.Result closed = client.verify(address, KEY);
        check(!closed.transportOk && !closed.ok(), "offline: stopped server fails closed");
        check(!closed.unauthorized(), "offline: stopped server is not auth failure");
        OwnerClient.Result closedAction = client.action(address, KEY, fly);
        check(!closedAction.transportOk && !closedAction.ok(), "offline: action fails closed");

        HttpServer publicMock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        publicMock.createContext("/", exchange -> {
            byte[] body = "<html>public minecraft server</html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        publicMock.start();
        try {
            OwnerClient.Result publicResult = client.verify("127.0.0.1:" + publicMock.getAddress().getPort(), KEY);
            check(publicResult.transportOk && publicResult.httpStatus == 200, "public: HTML server answers");
            check(!publicResult.ok() && !publicResult.unauthorized(), "public: HTML server cannot unlock");
            check("The server did not confirm ownership.".equals(publicResult.errorMessage()), "public: clear failure message");
        } finally {
            publicMock.stop(0);
        }
    }

    private static void check(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("FAILED: " + name);
        }
        passed++;
        System.out.println("PASS  " + name);
    }

    private static void expectJsonError(String text, String name) {
        try {
            MiniJson.parse(text);
        } catch (RuntimeException expected) {
            check(true, name);
            return;
        }
        check(false, name);
    }

    private static void expectAddressError(String address, String name) {
        try {
            OwnerClient.normalizeBaseUrl(address);
        } catch (IllegalArgumentException expected) {
            check(true, name);
            return;
        }
        check(false, name);
    }

    private static Response raw(int port, String method, String path, String key, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        connection.setRequestMethod(method);
        connection.setInstanceFollowRedirects(false);
        if (key != null) {
            connection.setRequestProperty("X-Owner-Key", key);
        }
        if (body != null) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = connection.getResponseCode();
        InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (stream != null) {
            byte[] buffer = new byte[1024];
            int read;
            try (InputStream in = stream) {
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
        }
        connection.disconnect();
        return new Response(status, new String(out.toByteArray(), StandardCharsets.UTF_8));
    }

    private static final class Response {
        final int status;
        final String body;

        Response(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private static final class FakeExecutor implements HackExecutor {
        final List<String> calls = Collections.synchronizedList(new ArrayList<>());

        @Override
        public List<String> onlinePlayers() {
            return Arrays.asList("Steve", "Alex");
        }

        @Override
        public Result execute(String action, Map<String, Object> params) {
            if ("throw".equals(action)) {
                throw new IllegalStateException("boom");
            }
            if ("reject".equals(action)) {
                return Result.error("Unknown action.");
            }
            calls.add(action + ":" + params.get("player"));
            return Result.ok("Ran " + action + " for " + params.get("player"));
        }
    }
}
