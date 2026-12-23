package dev.enscript.asymptotic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Model Context Protocol over Streamable HTTP, answering every POST with one JSON reply.
 * Serves both eras on one endpoint: stateless 2026-07-28 requests that carry their version
 * in _meta, and the older initialize handshake. No event streams, no sessions.
 * Keep this class free of game types so it can be checked offline.
 */
final class Mcp {
    static final String MODERN = "2026-07-28";
    /** Handshake versions, newest first. A missing version header means 2025-03-26. */
    static final List<String> LEGACY = Arrays.asList("2025-11-25", "2025-06-18", "2025-03-26");
    static final String PATH = "/mcp";
    private static final String META_VERSION = "io.modelcontextprotocol/protocolVersion";
    private static final String META_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities";
    private static final String META_SERVER = "io.modelcontextprotocol/serverInfo";
    private static final long LIST_TTL = 3_600_000;
    private static final int MAX_BODY = 1 << 20;
    // Keep nulls so JSON-RPC errors carry "id": null and tool results show empty fields. Don't escape
    // = < > as \u003d and so on: replies go to agents and local programs, never into HTML.
    private static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    interface Handler {
        JsonObject call(Args args) throws Failure;
    }

    /** A handler result member holding images. It is moved into the content list, not shown as text. */
    static final String IMAGES = "_images";

    /** Adds an image to a handler result. */
    static void image(JsonObject result, String mimeType, byte[] data) {
        JsonElement list = result.get(IMAGES);
        if (list == null) result.add(IMAGES, list = new JsonArray());
        JsonObject image = new JsonObject();
        image.addProperty("type", "image");
        image.addProperty("data", Base64.getEncoder().encodeToString(data));
        image.addProperty("mimeType", mimeType);
        list.getAsJsonArray().add(image);
    }

    /** A problem the agent can fix or work around. Returned as a tool result with isError set. */
    static final class Failure extends Exception {
        Failure(String message) { super(message); }
    }

    static final class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private static final class Tool {
        final JsonObject definition;
        final Handler handler;

        Tool(JsonObject definition, Handler handler) {
            this.definition = definition;
            this.handler = handler;
        }
    }

    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final JsonObject server = new JsonObject();
    private final String instructions;
    private Consumer<String> cancel = request -> { };
    private volatile int port;

    Mcp(String version, String instructions) {
        server.addProperty("name", "asymptotic");
        server.addProperty("title", "Asymptotic");
        server.addProperty("version", version);
        this.instructions = instructions;
    }

    /** Hints follow the MCP tool annotations. A tool that only reads should pass readOnly. */
    Mcp tool(String name, String title, String description, Schema input,
             boolean readOnly, boolean destructive, boolean idempotent, Handler handler) {
        JsonObject tool = new JsonObject();
        tool.addProperty("name", name);
        tool.addProperty("title", title);
        tool.addProperty("description", description);
        tool.add("inputSchema", input.build());
        JsonObject hints = new JsonObject();
        hints.addProperty("readOnlyHint", readOnly);
        if (!readOnly) {
            hints.addProperty("destructiveHint", destructive);
            hints.addProperty("idempotentHint", idempotent);
        }
        hints.addProperty("openWorldHint", false);
        tool.add("annotations", hints);
        tools.put(name, new Tool(tool, handler));
        return this;
    }

    /** Receives the JSON-RPC id of a request the client cancelled, as written by {@link Args#request}. */
    void onCancel(Consumer<String> listener) { cancel = listener; }

    /** Answers one HTTP request. The header function returns null for absent headers. */
    Reply handle(String method, String path, Function<String, String> header, String body) {
        String origin = header.apply("Origin");
        if (!local(header.apply("Host"), false) || (origin != null && !local(origin, true)))
            return new Reply(403, error(null, -32600, "Requests must come from this machine, not a web page"));
        if (!PATH.equals(path)) return new Reply(404, error(null, -32600, "MCP is served at " + PATH));
        if (!"POST".equals(method)) return new Reply(405, null);
        String version = header.apply("MCP-Protocol-Version");
        if (version != null && !MODERN.equals(version) && !LEGACY.contains(version))
            return new Reply(400, unsupported(null, version));
        JsonElement message;
        try {
            JsonReader reader = new JsonReader(new StringReader(body));
            reader.setLenient(false);
            message = JSON.getAdapter(JsonElement.class).read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing data");
        } catch (IOException | RuntimeException ex) {
            return new Reply(400, error(null, -32700, "Body is not valid JSON"));
        }
        if (message == null || !message.isJsonObject())
            return new Reply(400, error(null, -32600, "Send one JSON-RPC object per request"));
        JsonObject request = message.getAsJsonObject();
        if (!request.has("method")) return new Reply(202, null); // A response to a server request.
        String name = string(request, "method");
        JsonElement params = request.get("params");
        if (name == null || (params != null && !params.isJsonNull() && !params.isJsonObject()))
            return new Reply(400, error(null, -32600, "Invalid JSON-RPC message"));
        JsonObject p = params != null && params.isJsonObject() ? params.getAsJsonObject() : new JsonObject();
        JsonElement id = request.get("id");
        if (id == null) {
            if ("notifications/cancelled".equals(name) && p.has("requestId")) cancel.accept(p.get("requestId").toString());
            return new Reply(202, null);
        }
        if (!validId(id) || !"2.0".equals(string(request, "jsonrpc")))
            return new Reply(400, error(null, -32600, "Requests need jsonrpc 2.0 and a string or integer id"));
        JsonObject meta = object(p, "_meta");
        boolean modern = !"initialize".equals(name)
                && (MODERN.equals(version) || (meta != null && meta.has(META_VERSION)));
        return modern ? modern(id, name, p, meta, version, header) : legacy(id, name, p);
    }

    private Reply modern(JsonElement id, String method, JsonObject params, JsonObject meta,
                         String version, Function<String, String> header) {
        String asked = meta == null ? null : string(meta, META_VERSION);
        if (asked == null || object(meta, META_CAPABILITIES) == null)
            return new Reply(400, error(id, -32602, "params._meta needs " + META_VERSION + " and " + META_CAPABILITIES));
        if (!MODERN.equals(asked)) return new Reply(400, unsupported(id, asked));
        if (!asked.equals(version))
            return new Reply(400, error(id, -32020, "MCP-Protocol-Version header must match " + META_VERSION));
        if (!method.equals(header.apply("Mcp-Method")))
            return new Reply(400, error(id, -32020, "Mcp-Method header must match the request method"));
        switch (method) {
            case "server/discover": {
                JsonObject result = new JsonObject();
                JsonArray versions = new JsonArray();
                versions.add(new JsonPrimitive(MODERN));
                for (String v : LEGACY) versions.add(new JsonPrimitive(v));
                result.add("supportedVersions", versions);
                result.add("capabilities", capabilities(false));
                result.addProperty("instructions", instructions);
                return complete(id, cached(result));
            }
            case "tools/list": return complete(id, cached(list()));
            case "tools/call": {
                String tool = string(params, "name");
                if (tool == null || !tool.equals(decode(header.apply("Mcp-Name"))))
                    return new Reply(400, error(id, -32020, "Mcp-Name header must match the tool name"));
                return call(id, params, true);
            }
            default: return new Reply(404, error(id, -32601, "Method not found: " + method));
        }
    }

    private Reply legacy(JsonElement id, String method, JsonObject params) {
        switch (method) {
            case "initialize": {
                String asked = string(params, "protocolVersion");
                JsonObject result = new JsonObject();
                result.addProperty("protocolVersion", LEGACY.contains(asked) ? asked : LEGACY.get(0));
                result.add("capabilities", capabilities(true));
                result.add("serverInfo", server);
                result.addProperty("instructions", instructions);
                return ok(id, result);
            }
            case "ping": return ok(id, new JsonObject());
            case "tools/list": return ok(id, list());
            case "tools/call": return call(id, params, false);
            default: return new Reply(200, error(id, -32601, "Method not found: " + method));
        }
    }

    private JsonObject capabilities(boolean legacy) {
        JsonObject tools = new JsonObject();
        if (legacy) tools.addProperty("listChanged", false);
        JsonObject capabilities = new JsonObject();
        capabilities.add("tools", tools);
        return capabilities;
    }

    private JsonObject list() {
        JsonArray list = new JsonArray();
        for (Tool t : tools.values()) list.add(t.definition);
        JsonObject result = new JsonObject();
        result.add("tools", list);
        return result;
    }

    private Reply call(JsonElement id, JsonObject params, boolean modern) {
        Tool tool = tools.get(string(params, "name"));
        if (tool == null) return new Reply(200, error(id, -32602, "Unknown tool: " + string(params, "name")));
        JsonElement args = params.get("arguments");
        JsonObject result = new JsonObject();
        JsonArray content = new JsonArray();
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        try {
            if (args != null && !args.isJsonNull() && !args.isJsonObject()) throw new Failure("arguments must be an object");
            JsonObject values = args == null || args.isJsonNull() ? new JsonObject() : args.getAsJsonObject();
            JsonObject data = tool.handler.call(new Args(values, id.toString()));
            JsonElement images = data.remove(IMAGES);
            text.addProperty("text", JSON.toJson(data));
            content.add(text);
            if (images != null) for (JsonElement image : images.getAsJsonArray()) content.add(image);
            result.add("structuredContent", data);
            result.addProperty("isError", false);
        } catch (Failure ex) {
            text.addProperty("text", ex.getMessage());
            content.add(text);
            result.addProperty("isError", true);
        } catch (RuntimeException ex) {
            text.addProperty("text", "Internal error: " + ex);
            content.add(text);
            result.addProperty("isError", true);
        }
        result.add("content", content);
        return modern ? complete(id, result) : ok(id, result);
    }

    private static JsonObject cached(JsonObject result) {
        result.addProperty("ttlMs", LIST_TTL);
        result.addProperty("cacheScope", "public");
        return result;
    }

    private Reply complete(JsonElement id, JsonObject result) {
        result.addProperty("resultType", "complete");
        JsonObject meta = new JsonObject();
        meta.add(META_SERVER, server);
        result.add("_meta", meta);
        return ok(id, result);
    }

    /** Accepts loopback names on this server's port. Blocks DNS rebinding and browser pages. */
    private boolean local(String value, boolean origin) {
        if (value == null) return false;
        String rest = value;
        if (origin) {
            if (!rest.startsWith("http://")) return false;
            rest = rest.substring(7);
        }
        for (String name : new String[] {"127.0.0.1", "localhost", "[::1]"}) {
            if (rest.equalsIgnoreCase(name + ":" + port)) return true;
        }
        return false;
    }

    /** Header values may be sent as =?base64?...?= when they are not plain ASCII. */
    private static String decode(String value) {
        if (value == null || !value.startsWith("=?base64?") || !value.endsWith("?=")) return value;
        try {
            return new String(Base64.getDecoder().decode(value.substring(9, value.length() - 2)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean validId(JsonElement id) {
        if (!id.isJsonPrimitive()) return false;
        JsonPrimitive p = id.getAsJsonPrimitive();
        return p.isString() || (p.isNumber() && p.getAsDouble() == Math.rint(p.getAsDouble()));
    }

    private static String string(JsonObject object, String key) {
        JsonElement e = object.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement e = object == null ? null : object.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static Reply ok(JsonElement id, JsonObject result) {
        JsonObject reply = new JsonObject();
        reply.addProperty("jsonrpc", "2.0");
        reply.add("id", id);
        reply.add("result", result);
        return new Reply(200, JSON.toJson(reply));
    }

    private static String unsupported(JsonElement id, String requested) {
        JsonObject data = new JsonObject();
        JsonArray supported = new JsonArray();
        supported.add(new JsonPrimitive(MODERN));
        for (String v : LEGACY) supported.add(new JsonPrimitive(v));
        data.add("supported", supported);
        data.addProperty("requested", requested);
        return error(id, -32022, "Unsupported protocol version", data);
    }

    private static String error(JsonElement id, int code, String message) {
        return error(id, code, message, null);
    }

    private static String error(JsonElement id, int code, String message, JsonObject data) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        if (data != null) error.add("data", data);
        JsonObject reply = new JsonObject();
        reply.addProperty("jsonrpc", "2.0");
        reply.add("id", id == null ? JsonNull.INSTANCE : id);
        reply.add("error", error);
        return JSON.toJson(reply);
    }

    /** Serves this endpoint on a loopback port. Use port 0 to pick a free one. */
    HttpServer serve(int port, Executor executor) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        this.port = http.getAddress().getPort();
        http.createContext("/", this::exchange);
        http.setExecutor(executor);
        http.start();
        return http;
    }

    int port() { return port; }

    private void exchange(HttpExchange http) throws IOException {
        try {
            String body = read(http.getRequestBody());
            Reply reply = body == null ? new Reply(413, error(null, -32600, "Request is too large"))
                    : handle(http.getRequestMethod(), http.getRequestURI().getPath(),
                    http.getRequestHeaders()::getFirst, body);
            if (reply.status == 405) http.getResponseHeaders().set("Allow", "POST");
            if (reply.body == null) {
                http.sendResponseHeaders(reply.status, -1);
                return;
            }
            byte[] bytes = reply.body.getBytes(StandardCharsets.UTF_8);
            http.getResponseHeaders().set("Content-Type", "application/json");
            http.sendResponseHeaders(reply.status, bytes.length);
            try (OutputStream out = http.getResponseBody()) {
                out.write(bytes);
            }
        } finally {
            http.close();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) {
            if (bytes.size() + n > MAX_BODY) return null;
            bytes.write(buffer, 0, n);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    /** JSON Schema for a tool's arguments, which always form one object. */
    static final class Schema {
        private final JsonObject properties = new JsonObject();
        private final JsonArray required = new JsonArray();

        Schema number(String name, String description, boolean needed) {
            return add(name, "number", description, needed, null);
        }

        Schema integer(String name, String description, boolean needed) {
            return add(name, "integer", description, needed, null);
        }

        Schema bool(String name, String description) {
            return add(name, "boolean", description, false, null);
        }

        Schema string(String name, String description, boolean needed) {
            return add(name, "string", description, needed, null);
        }

        Schema choice(String name, String description, boolean needed, String... values) {
            return add(name, "string", description, needed, values);
        }

        /** Adds a property with a full JSON Schema, for arrays and nested objects. */
        Schema property(String name, JsonObject schema, boolean needed) {
            properties.add(name, schema);
            if (needed) required.add(new JsonPrimitive(name));
            return this;
        }

        private Schema add(String name, String type, String description, boolean needed, String[] values) {
            JsonObject property = new JsonObject();
            property.addProperty("type", type);
            property.addProperty("description", description);
            if (values != null) {
                JsonArray choices = new JsonArray();
                for (String v : values) choices.add(new JsonPrimitive(v));
                property.add("enum", choices);
            }
            properties.add(name, property);
            if (needed) required.add(new JsonPrimitive(name));
            return this;
        }

        JsonObject build() {
            JsonObject schema = new JsonObject();
            schema.addProperty("type", "object");
            schema.add("properties", properties);
            if (required.size() > 0) schema.add("required", required);
            schema.addProperty("additionalProperties", false);
            return schema;
        }
    }

    /** Typed access to tool arguments. Bad values become failures the agent can read. */
    static final class Args {
        private final JsonObject values;
        /** The JSON-RPC id of the call, matching the requestId of a later cancellation. */
        final String request;

        Args(JsonObject values, String request) {
            this.values = values;
            this.request = request;
        }

        boolean has(String name) {
            return values.has(name) && !values.get(name).isJsonNull();
        }

        double number(String name) throws Failure {
            JsonElement e = values.get(name);
            if (e == null || e.isJsonNull()) throw new Failure("Missing argument: " + name);
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber())
                throw new Failure(name + " must be a number");
            double d = e.getAsDouble();
            if (Double.isNaN(d) || Double.isInfinite(d) || Math.abs(d) > 3.0e7)
                throw new Failure(name + " is out of range");
            return d;
        }

        double number(String name, double fallback, double min, double max) throws Failure {
            if (!has(name)) return fallback;
            double d = number(name);
            if (d < min || d > max) throw new Failure(name + " must be between " + min + " and " + max);
            return d;
        }

        int integer(String name, int fallback, int min, int max) throws Failure {
            double d = number(name, fallback, min, max);
            if (d != Math.rint(d)) throw new Failure(name + " must be a whole number");
            return (int)d;
        }

        boolean bool(String name, boolean fallback) throws Failure {
            if (!has(name)) return fallback;
            JsonElement e = values.get(name);
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean())
                throw new Failure(name + " must be true or false");
            return e.getAsBoolean();
        }

        String string(String name) throws Failure {
            JsonElement e = values.get(name);
            if (e == null || e.isJsonNull()) throw new Failure("Missing argument: " + name);
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString())
                throw new Failure(name + " must be a string");
            return e.getAsString();
        }

        String string(String name, String fallback) throws Failure {
            return has(name) ? string(name) : fallback;
        }

        /** The argument as given, or null when absent. Callers validate its shape. */
        JsonElement raw(String name) {
            return has(name) ? values.get(name) : null;
        }

        JsonArray array(String name) throws Failure {
            JsonElement e = raw(name);
            if (e == null) throw new Failure("Missing argument: " + name);
            if (!e.isJsonArray()) throw new Failure(name + " must be an array");
            return e.getAsJsonArray();
        }

        void only(String... names) throws Failure {
            List<String> known = Arrays.asList(names);
            for (Map.Entry<String, JsonElement> e : values.entrySet()) {
                if (!known.contains(e.getKey())) throw new Failure("Unknown argument: " + e.getKey());
            }
        }
    }
}
