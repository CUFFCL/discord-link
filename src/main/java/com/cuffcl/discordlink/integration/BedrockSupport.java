package com.cuffcl.discordlink.integration;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.geysermc.floodgate.api.FloodgateApi;

/** Marks Bedrock players (joined through Geyser and Floodgate) in Discord output. Inactive without Floodgate. */
public final class BedrockSupport {

    private final boolean available;

    public BedrockSupport() {
        this.available = Bukkit.getPluginManager().isPluginEnabled("floodgate");
    }

    public boolean available() {
        return available;
    }

    public boolean isBedrock(UUID uuid) {
        if (!available) {
            return false;
        }
        try {
            return FloodgateApi.getInstance().isFloodgateId(uuid);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** The name with " (Bedrock)" appended for Bedrock players. */
    public String label(UUID uuid, String minecraftName) {
        return isBedrock(uuid) ? minecraftName + " (Bedrock)" : minecraftName;
    }
}
