package com.icebear67.jeimcp.server.handler;

import com.icebear67.jeimcp.server.McpServer;
import com.icebear67.jeimcp.server.SseClient;
import com.mojang.logging.LogUtils;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.UUID;

/**
 * Handles {@code GET /sse} requests.
 *
 * <p>For each incoming connection the handler:</p>
 * <ol>
 *   <li>Generates a unique session ID.</li>
 *   <li>Registers a new {@link SseClient} in the server session map.</li>
 *   <li>Sends the MCP {@code endpoint} event so the client knows where to
 *       POST its messages.</li>
 *   <li>Keeps the connection alive with periodic heartbeat comments until the
 *       client disconnects.</li>
 * </ol>
 */
public class SseHandler implements HttpHandler {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long HEARTBEAT_INTERVAL_MS = 15_000;

    private final McpServer server;

    public SseHandler(McpServer server) {
        this.server = server;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }

        addCorsHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
        // 0 → chunked / streaming body
        exchange.sendResponseHeaders(200, 0);

        String sessionId = UUID.randomUUID().toString();
        SseClient client = new SseClient(sessionId, exchange.getResponseBody());
        server.getSessions().put(sessionId, client);
        LOGGER.info("[JEI-MCP] SSE client connected – session {}", sessionId);

        // Inform the MCP client of the message endpoint (MCP SSE transport spec §3.1)
        client.sendEvent("endpoint", "/messages?sessionId=" + sessionId);

        try {
            while (!client.isClosed()) {
                Thread.sleep(HEARTBEAT_INTERVAL_MS);
                client.sendHeartbeat();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            server.getSessions().remove(sessionId);
            LOGGER.info("[JEI-MCP] SSE client disconnected – session {}", sessionId);
            exchange.close();
        }
    }

    private static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }
}
