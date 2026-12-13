package com.nexauth;

import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;

/** Talks to the official Floodgate API through reflection so NexAuth also runs without Floodgate. */
public final class FloodgateHook {

    private volatile Object api;
    private volatile Method isFloodgatePlayer;

    public boolean isInstalled() {
        return Bukkit.getPluginManager().getPlugin("floodgate") != null;
    }

    public boolean isBedrock(UUID uuid) {
        if (!resolve()) return false;
        try {
            return (Boolean) isFloodgatePlayer.invoke(api, uuid);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean resolve() {
        if (api != null && isFloodgatePlayer != null) return true;
        if (!isInstalled()) return false;
        try {
            Class<?> clazz = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object instance = clazz.getMethod("getInstance").invoke(null);
            if (instance == null) return false;
            Method method = clazz.getMethod("isFloodgatePlayer", UUID.class);
            this.isFloodgatePlayer = method;
            this.api = instance;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
