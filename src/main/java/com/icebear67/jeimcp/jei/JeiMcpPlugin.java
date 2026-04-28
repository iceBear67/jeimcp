package com.icebear67.jeimcp.jei;

import com.icebear67.jeimcp.JeiMcpMod;
import com.mojang.logging.LogUtils;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/**
 * JEI plugin that captures the {@link IJeiRuntime} and stores it in
 * {@link JeiRuntimeHolder} so that the HTTP MCP server can query recipe data
 * from any thread.
 */
@JeiPlugin
public class JeiMcpPlugin implements IModPlugin {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation PLUGIN_ID =
            ResourceLocation.fromNamespaceAndPath(JeiMcpMod.MOD_ID, "plugin");

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_ID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        LOGGER.info("[JEI-MCP] JEI runtime available – recipe queries are now live");
        Minecraft mc = Minecraft.getInstance();
        JeiRuntimeHolder.setRuntime(jeiRuntime,
                mc.level != null ? mc.level.registryAccess() : null);
    }

    @Override
    public void onRuntimeUnavailable() {
        LOGGER.info("[JEI-MCP] JEI runtime no longer available");
        JeiRuntimeHolder.clearRuntime();
    }
}
