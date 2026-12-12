package com.cuffcl.discordlink.minecraft;

import com.cuffcl.discordlink.DiscordLinkPlugin;
import java.util.logging.Level;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Keeps the stored Minecraft name, and the Discord nickname built from it, current after a name change. */
public final class JoinListener implements Listener {

    private final DiscordLinkPlugin plugin;

    public JoinListener(DiscordLinkPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        String name = event.getPlayer().getName();
        plugin.links().rename(event.getPlayer().getUniqueId(), name).whenComplete((previous, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not update the stored name of " + name, error);
            } else {
                previous.ifPresent(account -> plugin.bot().renamed(account.discordId(), name));
            }
        });
    }
}
