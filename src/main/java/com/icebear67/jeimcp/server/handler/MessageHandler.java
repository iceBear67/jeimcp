package com.icebear67.jeimcp.server.handler;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.icebear67.jeimcp.mcp.McpDispatcher;
import com.icebear67.jeimcp.server.McpServer;
import com.icebear67.jeimcp.server.SseClient;
import com.mojang.logging.LogUtils;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Handles {@code POST /messages?sessionId=&lt;id&gt;} requests.
 *
 * <p>Reads a JSON-RPC 2.0 request body, dispatches it via {@link McpDispatcher},
 * and if the dispatcher returns a non-null response it is pushed back to the
 * client via its SSE stream.  The HTTP response is always {@code 202 Accepted}
 * (per the MCP SSE transport spec) so the actual result travels over SSE.</p>
 */
public class MessageHandler implements HttpHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final McpServer server;

    public MessageHandler(McpServer server) {
        this.server = server;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange);

        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }

        String sessionId = extractSessionId(exchange.getRequestURI().getQuery());
        SseClient client = sessionId != null ? server.getSessions().get(sessionId) : null;

        if (client == null || client.isClosed()) {
            sendText(exchange, 404, "{\"error\":\"Session not found or expired\"}");
            return;
        }

        String body;
        try (InputStream is = exchange.getRequestBody()) {
            body = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        LOGGER.debug("[JEI-MCP] → session {} body: {}", sessionId, body);

        try {
            JsonObject request = JsonParser.parseString(body).getAsJsonObject();
            String response = McpDispatcher.dispatch(request);
            if (response != null) {
                client.sendEvent("message", response);
            }
            // Always acknowledge with 202 per MCP SSE transport spec
            sendText(exchange, 202, "");
        } catch (Exception e) {
            LOGGER.warn("[JEI-MCP] Malformed message from session {}: {}", sessionId, e.getMessage());
            sendText(exchange, 400, "{\"error\":\"Invalid JSON-RPC message\"}");
        }
    }

    // -------------------------------------------------------------------------

    private static String extractSessionId(String query) {
        if (query == null) return null;
        for (String param : query.split("&")) {
            if (param.startsWith("sessionId=")) {
                return param.substring("sessionId=".length());
            }
        }
        return null;
    }

    private static void sendText(HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (var os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
        exchange.close();
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }
}
