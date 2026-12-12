package com.cuffcl.discordlink.minecraft;

import com.cuffcl.discordlink.DiscordLinkPlugin;
import com.cuffcl.discordlink.config.Messages;
import com.cuffcl.discordlink.integration.VaultRanks;
import com.cuffcl.discordlink.link.LinkedAccount;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** {@code /profile [player]}: Discord link, playtime, first join and rank. */
public final class ProfileCommand implements TabExecutor {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault());
    private static final String RULE = "&8&m----------------------------------------";

    private final DiscordLinkPlugin plugin;
    private final VaultRanks ranks;

    public ProfileCommand(DiscordLinkPlugin plugin, VaultRanks ranks) {
        this.plugin = plugin;
        this.ranks = ranks;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        OfflinePlayer target;
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Messages.format("&7Usage: &f/" + label + " <player>"));
                return true;
            }
            if (!player.hasPermission("discordlink.use")) {
                plugin.messages().send(sender, "no-permission");
                return true;
            }
            target = player;
        } else {
            if (!sender.hasPermission("discordlink.profile.others")) {
                plugin.messages().send(sender, "no-permission");
                return true;
            }
            target = Bukkit.getOfflinePlayerIfCached(args[0]);
            if (target == null) {
                plugin.messages().send(sender, "player-not-found");
                return true;
            }
        }
        show(sender, target);
        return true;
    }

    private void show(CommandSender sender, OfflinePlayer target) {
        List<Component> lines = new ArrayList<>();
        lines.add(Messages.format(RULE));
        lines.add(Messages.format("&b&lProfile: &f%name%", Map.of("name", target.getName() == null ? "Unknown" : target.getName())));
        String playtime = duration(target.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L);
        String firstJoined = target.getFirstPlayed() > 0 ? DATE.format(Instant.ofEpochMilli(target.getFirstPlayed())) : "Unknown";
        String rank = target instanceof Player online
                ? ranks.primaryGroup(online).orElse("Default")
                : "Unavailable while offline";

        plugin.links().byUuid(target.getUniqueId())
                .thenCompose(account -> account
                        .map(linked -> plugin.bot().username(linked.discordId()).thenApply(name -> discordLines(linked, name)))
                        .orElseGet(() -> CompletableFuture.completedFuture(List.of(Messages.format("&7Discord: &cNot linked")))))
                .whenComplete((discord, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.getLogger().log(Level.SEVERE, "Could not show the profile of " + target.getName(), error);
                        plugin.messages().send(sender, "error");
                        return;
                    }
                    lines.addAll(discord);
                    lines.add(Messages.format("&7Playtime: &f" + playtime));
                    lines.add(Messages.format("&7First joined: &f" + firstJoined));
                    lines.add(Messages.format("&7Rank: &f%rank%", Map.of("rank", rank)));
                    lines.add(Messages.format(RULE));
                    lines.forEach(sender::sendMessage);
                }));
    }

    private static List<Component> discordLines(LinkedAccount account, String discordName) {
        return List.of(Messages.format("&7Discord: &f%name%", Map.of("name", discordName)),
                Messages.format("&7Linked since: &f" + DATE.format(Instant.ofEpochMilli(account.linkedAt()))));
    }

    static String duration(long totalSeconds) {
        long days = totalSeconds / 86_400;
        long hours = totalSeconds % 86_400 / 3_600;
        long minutes = totalSeconds % 3_600 / 60;
        StringBuilder text = new StringBuilder();
        if (days > 0) {
            text.append(days).append("d ");
        }
        if (days > 0 || hours > 0) {
            text.append(hours).append("h ");
        }
        return text.append(minutes).append('m').toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && sender.hasPermission("discordlink.profile.others") ? null : List.of();
    }
}
