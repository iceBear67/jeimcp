package com.icebear67.jeimcp.jei;

import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.RegistryAccess;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe holder for the JEI runtime and the Minecraft registry access.
 *
 * <p>The runtime is populated by {@link JeiMcpPlugin} on the game thread and read
 * by the HTTP server's worker threads – hence the use of {@link AtomicReference} and
 * {@code volatile}.</p>
 */
public final class JeiRuntimeHolder {

    private static final AtomicReference<IJeiRuntime> runtimeRef = new AtomicReference<>();
    private static volatile @Nullable RegistryAccess registryAccess;

    private JeiRuntimeHolder() {}

    /**
     * Called by {@link JeiMcpPlugin} when JEI becomes available.
     *
     * @param runtime      live JEI runtime
     * @param regAccess    registry access from the current level (may be {@code null}
     *                     if the level is not yet loaded)
     */
    public static void setRuntime(IJeiRuntime runtime, @Nullable RegistryAccess regAccess) {
        runtimeRef.set(runtime);
        registryAccess = regAccess;
    }

    /** Called when JEI unloads (e.g. when the player leaves a world). */
    public static void clearRuntime() {
        runtimeRef.set(null);
        registryAccess = null;
    }

    /** Returns the live JEI runtime, or {@code null} if JEI is not available. */
    public static @Nullable IJeiRuntime getRuntime() {
        return runtimeRef.get();
    }

    /**
     * Returns the {@link RegistryAccess} captured when JEI initialised, or
     * {@code null} when unavailable (the caller must handle this gracefully).
     */
    public static @Nullable RegistryAccess getRegistryAccess() {
        return registryAccess;
    }

    /** Returns {@code true} if the JEI runtime is currently available. */
    public static boolean isAvailable() {
        return runtimeRef.get() != null;
    }
}
