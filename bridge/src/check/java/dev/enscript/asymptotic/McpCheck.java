package dev.enscript.asymptotic;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class McpCheck {
    private static Mcp mcp;
    private static String cancelled;

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        h.put("Host", "127.0.0.1:" + mcp.port());
        return h;
    }

    private static Map<String, String> modern(String method, String tool) {
        Map<String, String> h = headers();
        h.put("MCP-Protocol-Version", Mcp.MODERN);
        h.put("Mcp-Method", method);
        if (tool != null) h.put("Mcp-Name", tool);
        return h;
    }

    private static Mcp.Reply post(Map<String, String> headers, String body) {
        return mcp.handle("POST", Mcp.PATH, headers::get, body);
    }

    private static JsonObject json(Mcp.Reply reply) {
        return new com.google.gson.Gson().fromJson(reply.body, JsonObject.class);
    }

    private static int code(Mcp.Reply reply) {
        return json(reply).getAsJsonObject("error").get("code").getAsInt();
    }

    private static String request(String method, String params) {
        return "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + method + "\",\"params\":" + params + "}";
    }

    private static String meta(String rest) {
        return "{\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + Mcp.MODERN
                + "\",\"io.modelcontextprotocol/clientCapabilities\":{}}" + rest + "}";
    }

    public static void main(String[] args) throws Exception {
        mcp = new Mcp("test", "Test server");
        mcp.tool("echo", "Echo", "Returns its argument.", new Mcp.Schema().string("text", "Text", true),
                true, false, true, a -> {
                    a.only("text");
                    JsonObject out = new JsonObject();
                    out.addProperty("text", a.string("text"));
                    return out;
                });
        mcp.tool("fail", "Fail", "Always fails.", new Mcp.Schema(), false, false, false, a -> {
            throw new Mcp.Failure("Not here");
        });
        JsonObject sizes = new JsonObject();
        sizes.addProperty("type", "array");
        mcp.tool("picture", "Picture", "Returns an image.", new Mcp.Schema().property("sizes", sizes, true),
                true, false, true, a -> {
                    a.only("sizes");
                    JsonObject out = new JsonObject();
                    out.addProperty("count", a.array("sizes").size());
                    Mcp.image(out, "image/png", new byte[] {1, 2, 3});
                    return out;
                });
        mcp.onCancel(id -> cancelled = id);
        ExecutorService pool = Executors.newCachedThreadPool();
        HttpServer server = mcp.serve(0, pool);
        try {
            legacy();
            modern();
            guards();
            http();
        } finally {
            server.stop(0);
            pool.shutdownNow();
        }
    }

    private static void legacy() {
        JsonObject init = json(post(headers(), request("initialize",
                "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}")))
                .getAsJsonObject("result");
        check("2025-06-18".equals(init.get("protocolVersion").getAsString()), "echo supported version");
        check(init.getAsJsonObject("capabilities").has("tools"), "tools capability");
        check("asymptotic".equals(init.getAsJsonObject("serverInfo").get("name").getAsString()), "server info");
        JsonObject other = json(post(headers(), request("initialize", "{\"protocolVersion\":\"1999-01-01\"}")))
                .getAsJsonObject("result");
        check(Mcp.LEGACY.get(0).equals(other.get("protocolVersion").getAsString()), "offer newest handshake version");

        Mcp.Reply note = post(headers(), "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        check(note.status == 202 && note.body == null, "notification accepted without body");
        check(json(post(headers(), request("ping", "{}"))).getAsJsonObject("result").entrySet().isEmpty(), "ping");

        JsonObject list = json(post(headers(), request("tools/list", "{}"))).getAsJsonObject("result");
        JsonObject echo = list.getAsJsonArray("tools").get(0).getAsJsonObject();
        check("echo".equals(echo.get("name").getAsString()), "tool listed in order");
        check(!echo.getAsJsonObject("inputSchema").get("additionalProperties").getAsBoolean(), "closed schema");
        check(!list.has("resultType"), "legacy results stay unchanged");

        JsonObject call = json(post(headers(), request("tools/call",
                "{\"name\":\"echo\",\"arguments\":{\"text\":\"hi\"}}"))).getAsJsonObject("result");
        check(!call.get("isError").getAsBoolean(), "tool succeeds");
        check("hi".equals(call.getAsJsonObject("structuredContent").get("text").getAsString()), "structured result");
        check(call.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString().contains("hi"),
                "text mirrors the structured result");
        Mcp.Reply raw = post(headers(), request("tools/call", "{\"name\":\"echo\",\"arguments\":{\"text\":\"a=b<c>\"}}"));
        check(raw.body.contains("a=b<c>") && !raw.body.contains("\\u003d"), "replies are not HTML-escaped");

        JsonObject picture = list.getAsJsonArray("tools").get(2).getAsJsonObject();
        check("array".equals(picture.getAsJsonObject("inputSchema").getAsJsonObject("properties")
                .getAsJsonObject("sizes").get("type").getAsString()), "full schema for a property");
        JsonObject image = json(post(headers(), request("tools/call",
                "{\"name\":\"picture\",\"arguments\":{\"sizes\":[1,2]}}"))).getAsJsonObject("result");
        JsonObject second = image.getAsJsonArray("content").get(1).getAsJsonObject();
        check("image".equals(second.get("type").getAsString()) && "AQID".equals(second.get("data").getAsString())
                && "image/png".equals(second.get("mimeType").getAsString()), "image follows the text");
        check(!image.getAsJsonObject("structuredContent").has(Mcp.IMAGES)
                && image.getAsJsonObject("structuredContent").get("count").getAsInt() == 2, "images stay out of the data");
        JsonObject notArray = json(post(headers(), request("tools/call",
                "{\"name\":\"picture\",\"arguments\":{\"sizes\":3}}"))).getAsJsonObject("result");
        check(notArray.get("isError").getAsBoolean(), "array arguments are checked");

        JsonObject bad = json(post(headers(), request("tools/call",
                "{\"name\":\"echo\",\"arguments\":{\"text\":\"hi\",\"loud\":true}}"))).getAsJsonObject("result");
        check(bad.get("isError").getAsBoolean(), "argument problems are tool errors");
        JsonObject fail = json(post(headers(), request("tools/call", "{\"name\":\"fail\"}"))).getAsJsonObject("result");
        check(fail.get("isError").getAsBoolean()
                && "Not here".equals(fail.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString()),
                "failure message reaches the agent");
        check(code(post(headers(), request("tools/call", "{\"name\":\"nope\"}"))) == -32602, "unknown tool");
        check(code(post(headers(), request("resources/list", "{}"))) == -32601, "unknown method");

        post(headers(), "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":7}}");
        check("7".equals(cancelled), "cancellation reaches the listener");
    }

    private static void modern() {
        JsonObject discover = json(post(modern("server/discover", null), request("server/discover", meta(""))))
                .getAsJsonObject("result");
        check("complete".equals(discover.get("resultType").getAsString()), "result type");
        check(discover.getAsJsonArray("supportedVersions").toString().contains(Mcp.MODERN), "supported versions");
        check(discover.has("ttlMs") && discover.has("cacheScope"), "discover caching hints");
        check(discover.getAsJsonObject("_meta").has("io.modelcontextprotocol/serverInfo"), "server info in _meta");

        JsonObject list = json(post(modern("tools/list", null), request("tools/list", meta(""))))
                .getAsJsonObject("result");
        check(list.getAsJsonArray("tools").size() == 3 && list.has("ttlMs"), "modern tool list");

        String call = request("tools/call", meta(",\"name\":\"echo\",\"arguments\":{\"text\":\"hi\"}"));
        JsonObject result = json(post(modern("tools/call", "echo"), call)).getAsJsonObject("result");
        check("complete".equals(result.get("resultType").getAsString()) && !result.get("isError").getAsBoolean(),
                "modern call");
        String encoded = "=?base64?" + Base64.getEncoder().encodeToString("echo".getBytes(StandardCharsets.UTF_8)) + "?=";
        check(post(modern("tools/call", encoded), call).status == 200, "base64 Mcp-Name");

        Mcp.Reply wrongName = post(modern("tools/call", "fail"), call);
        check(wrongName.status == 400 && code(wrongName) == -32020, "Mcp-Name must match");
        Mcp.Reply wrongMethod = post(modern("tools/list", "echo"), call);
        check(wrongMethod.status == 400 && code(wrongMethod) == -32020, "Mcp-Method must match");
        Map<String, String> noHeader = headers();
        noHeader.put("Mcp-Method", "tools/list");
        Mcp.Reply mismatch = post(noHeader, request("tools/list", meta("")));
        check(mismatch.status == 400 && code(mismatch) == -32020, "version header must match _meta");
        Mcp.Reply noCaps = post(modern("tools/list", null), request("tools/list",
                "{\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"" + Mcp.MODERN + "\"}}"));
        check(noCaps.status == 400 && code(noCaps) == -32602, "client capabilities required");
        Mcp.Reply ping = post(modern("ping", null), request("ping", meta("")));
        check(ping.status == 404 && code(ping) == -32601, "ping is gone in the stateless era");
    }

    private static void guards() {
        Map<String, String> h = headers();
        h.put("MCP-Protocol-Version", "1999-01-01");
        Mcp.Reply old = post(h, request("tools/list", "{}"));
        check(old.status == 400 && code(old) == -32022, "unsupported version header");

        h = headers();
        h.put("Origin", "https://example.com");
        check(post(h, request("ping", "{}")).status == 403, "browser origin rejected");
        h.put("Origin", "http://localhost:" + mcp.port());
        check(post(h, request("ping", "{}")).status == 200, "local origin allowed");
        h = headers();
        h.put("Host", "attacker.example:" + mcp.port());
        check(post(h, request("ping", "{}")).status == 403, "rebound host rejected");

        check(mcp.handle("GET", Mcp.PATH, headers()::get, "").status == 405, "no event stream");
        check(mcp.handle("POST", "/other", headers()::get, "{}").status == 404, "single endpoint");
        Mcp.Reply garbage = post(headers(), "{\"jsonrpc\":");
        check(garbage.status == 400 && code(garbage) == -32700, "parse error");
        check(json(garbage).has("id") && json(garbage).get("id").isJsonNull(), "parse error keeps a null id");
        Mcp.Reply batch = post(headers(), "[" + request("ping", "{}") + "]");
        check(batch.status == 400 && code(batch) == -32600, "batches rejected");
        check(post(headers(), "{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"ping\"}").status == 400, "null id");
    }

    private static void http() throws Exception {
        URL url = new URL("http://127.0.0.1:" + mcp.port() + Mcp.PATH);
        HttpURLConnection post = (HttpURLConnection)url.openConnection();
        post.setRequestMethod("POST");
        post.setDoOutput(true);
        post.setRequestProperty("Content-Type", "application/json");
        post.setRequestProperty("Accept", "application/json, text/event-stream");
        try (OutputStream out = post.getOutputStream()) {
            out.write(request("initialize", "{\"protocolVersion\":\"2025-11-25\"}").getBytes(StandardCharsets.UTF_8));
        }
        check(post.getResponseCode() == 200, "HTTP status");
        check(post.getContentType().startsWith("application/json"), "JSON content type");
        try (InputStream in = post.getInputStream()) {
            String body = new String(readAll(in), StandardCharsets.UTF_8);
            check(body.contains("\"protocolVersion\":\"2025-11-25\""), "HTTP round trip");
        }
        HttpURLConnection get = (HttpURLConnection)url.openConnection();
        check(get.getResponseCode() == 405 && "POST".equals(get.getHeaderField("Allow")), "GET answered with Allow");
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        return out.toByteArray();
    }
}
