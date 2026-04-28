package com.icebear67.jeimcp.server;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Represents a single connected SSE (Server-Sent Events) client.
 *
 * <p>All writes are serialised through a {@link ReentrantLock} so that the SSE
 * handler's heartbeat thread and the message handler's response thread do not
 * interleave bytes on the same stream.</p>
 */
public class SseClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final String sessionId;
    private final OutputStream out;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile boolean closed = false;

    public SseClient(String sessionId, OutputStream out) {
        this.sessionId = sessionId;
        this.out = out;
    }

    /**
     * Writes an SSE frame to the client.
     *
     * @param eventType the value of the {@code event:} field
     * @param data      the value of the {@code data:} field (must be a single line
     *                  of JSON per MCP spec)
     */
    public void sendEvent(String eventType, String data) {
        if (closed) return;
        lock.lock();
        try {
            String frame = "event: " + eventType + "\ndata: " + data + "\n\n";
            out.write(frame.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException e) {
            LOGGER.debug("[JEI-MCP] SSE client {} disconnected during write", sessionId);
            closed = true;
        } finally {
            lock.unlock();
        }
    }

    /** Sends an SSE comment (":") as a keep-alive heartbeat. */
    public void sendHeartbeat() {
        if (closed) return;
        lock.lock();
        try {
            out.write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException e) {
            closed = true;
        } finally {
            lock.unlock();
        }
    }

    public boolean isClosed() {
        return closed;
    }

    public String getSessionId() {
        return sessionId;
    }
}
