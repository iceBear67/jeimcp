package com.icebear67.jeimcp;

import com.icebear67.jeimcp.server.McpServer;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

/**
 * Main entry point for the JEI MCP mod.
 *
 * <p>On client setup this mod starts a lightweight HTTP server that implements the
 * <a href="https://spec.modelcontextprotocol.io/">Model Context Protocol (MCP)</a> over
 * Server-Sent Events (SSE).  AI assistants and other MCP clients can connect to the
 * server and call tools such as {@code search_recipes}, {@code list_recipe_categories},
 * and {@code get_item_recipes} to query JEI recipe data at runtime.</p>
 *
 * <p>The listening port defaults to {@code 8080} and can be overridden with the JVM
 * system property {@code -Djeimcp.port=<port>}.</p>
 */
@Mod(JeiMcpMod.MOD_ID)
public class JeiMcpMod {

    public static final String MOD_ID = "jeimcp";
    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile McpServer mcpServer;

    public JeiMcpMod(IEventBus modEventBus, ModContainer modContainer) {
        // FMLClientSetupEvent fires only on the physical client, which is exactly
        // where JEI (a client-side mod) is available.
        modEventBus.addListener(this::onClientSetup);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        int port = Integer.getInteger("jeimcp.port", 8080);
        LOGGER.info("[JEI-MCP] Starting MCP server on port {}", port);
        mcpServer = new McpServer(port);
        mcpServer.start();
        LOGGER.info("[JEI-MCP] MCP server running – connect to http://127.0.0.1:{}/sse", port);

        // Ensure the HTTP server is stopped cleanly when the JVM exits
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (mcpServer != null) {
                mcpServer.stop();
            }
        }, "jeimcp-shutdown"));
    }

    /** Returns the running {@link McpServer}, or {@code null} if not yet started. */
    public static McpServer getMcpServer() {
        return mcpServer;
    }
}
