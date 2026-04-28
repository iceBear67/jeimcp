package com.icebear67.jeimcp.server;

import com.icebear67.jeimcp.server.handler.MessageHandler;
import com.icebear67.jeimcp.server.handler.SseHandler;
import com.mojang.logging.LogUtils;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Lightweight HTTP server built on top of the JDK's built-in
 * {@link com.sun.net.httpserver.HttpServer}.
 *
 * <p>Two endpoints are registered:</p>
 * <ul>
 *   <li>{@code GET /sse} – Server-Sent Events stream used to push JSON-RPC
 *       responses back to MCP clients.</li>
 *   <li>{@code POST /messages?sessionId=&lt;id&gt;} – endpoint through which MCP
 *       clients send JSON-RPC requests.</li>
 * </ul>
 */
public class McpServer {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final int port;
    private HttpServer httpServer;
    private final Map<String, SseClient> sessions = new ConcurrentHashMap<>();

    public McpServer(int port) {
        this.port = port;
    }

    /** Starts the HTTP server. Logs an error and returns silently if binding fails. */
    public void start() {
        try {
            httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            httpServer.createContext("/sse", new SseHandler(this));
            httpServer.createContext("/messages", new MessageHandler(this));
            httpServer.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            httpServer.start();
            LOGGER.info("[JEI-MCP] HTTP server bound to 127.0.0.1:{}", port);
        } catch (IOException e) {
            LOGGER.error("[JEI-MCP] Failed to start HTTP server on port {}", port, e);
        }
    }

    /** Stops the HTTP server, waiting up to one second for in-flight requests. */
    public void stop() {
        if (httpServer != null) {
            httpServer.stop(1);
            LOGGER.info("[JEI-MCP] HTTP server stopped");
        }
    }

    /** Returns the live session map (keyed by session UUID). */
    public Map<String, SseClient> getSessions() {
        return sessions;
    }

    public int getPort() {
        return port;
    }
}
