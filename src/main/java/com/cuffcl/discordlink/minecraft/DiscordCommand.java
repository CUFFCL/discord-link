package com.cuffcl.discordlink.minecraft;

import com.cuffcl.discordlink.DiscordLinkPlugin;
import com.cuffcl.discordlink.config.Messages;
import com.cuffcl.discordlink.discord.Broadcaster;
import com.cuffcl.discordlink.integration.PunishmentNotifier;
import com.cuffcl.discordlink.link.LinkResults.CodeResult;
import com.cuffcl.discordlink.link.LinkResults.UnlinkResult;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.dv8tion.jda.api.JDA;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/**
 * {@code /discord <link|status|unlink|broadcast|reload|notifypunish>} and the shortcuts {@code /link},
 * {@code /unlink} and {@code /discordbroadcast}. Permissions are checked here rather than in plugin.yml so players
 * see the configurable no-permission message.
 */
public final class DiscordCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("link", "status", "unlink", "broadcast", "reload", "notifypunish");

    private final DiscordLinkPlugin plugin;
    private final PunishmentNotifier punishments;

    public DiscordCommand(DiscordLinkPlugin plugin, PunishmentNotifier punishments) {
        this.plugin = plugin;
        this.punishments = punishments;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "link" -> link(sender);
            case "unlink" -> unlink(sender);
            case "discordbroadcast" -> broadcast(sender, args);
            default -> {
                String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                String[] rest = args.length == 0 ? args : Arrays.copyOfRange(args, 1, args.length);
                switch (sub) {
                    case "link" -> link(sender);
                    case "status" -> status(sender);
                    case "unlink" -> unlink(sender);
                    case "broadcast" -> broadcast(sender, rest);
                    case "reload" -> reload(sender);
                    case "notifypunish" -> notifyPunish(sender, rest);
                    default -> sender.sendMessage(Messages.format("&7Usage: &f/" + label + " <link|status|unlink>"));
                }
            }
        }
        return true;
    }

    private Messages messages() {
        return plugin.messages();
    }

    private Player player(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages().send(sender, "players-only");
            return null;
        }
        if (!player.hasPermission("discordlink.use")) {
            messages().send(sender, "no-permission");
            return null;
        }
        return player;
    }

    private boolean allowed(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        messages().send(sender, "no-permission");
        return false;
    }

    /** Runs {@code then} on the server thread if the player is still online; reports errors to the player. */
    private <T> BiConsumer<T, Throwable> forPlayer(Player player, String what, Consumer<T> then) {
        return (result, error) -> plugin.sync(() -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not " + what + " for " + player.getName(), error);
                messages().send(player, "error");
                return;
            }
            then.accept(result);
        });
    }

    private void link(CommandSender sender) {
        Player player = player(sender);
        if (player == null) {
            return;
        }
        plugin.links().requestCode(player.getUniqueId(), player.getName())
                .whenComplete(forPlayer(player, "issue a link code", result -> {
                    if (result instanceof CodeResult.Issued issued) {
                        String code = issued.code().code();
                        long minutes = Math.max(1, (issued.code().expiresAt() - System.currentTimeMillis() + 59_999) / 60_000);
                        Map<String, String> values = Map.of("code", code, "minutes", String.valueOf(minutes));
                        messages().send(player, "link-generated", values);
                        messages().send(player, "link-instructions", values);
                        LinkMenu.sendInvite(player, plugin.settings().discord().inviteUrl());
                        LinkMenu.open(player, issued.code(), minutes, plugin);
                    } else if (result instanceof CodeResult.AlreadyLinked linked) {
                        plugin.bot().username(linked.account().discordId()).thenAccept(name -> plugin.sync(() ->
                                messages().send(player, "already-linked", Map.of("discord_username", name))));
                    } else if (result instanceof CodeResult.Cooldown cooldown) {
                        messages().send(player, "link-cooldown", Map.of(
                                "seconds", String.valueOf(cooldown.secondsRemaining()),
                                "time", duration(cooldown.secondsRemaining())));
                    }
                }));
    }

    private void status(CommandSender sender) {
        Player player = player(sender);
        if (player == null) {
            return;
        }
        plugin.links().byUuid(player.getUniqueId()).whenComplete(forPlayer(player, "look up the link", account -> {
            if (account.isEmpty()) {
                messages().send(player, "status-not-linked");
                return;
            }
            plugin.bot().username(account.get().discordId()).thenAccept(name -> plugin.sync(() ->
                    messages().send(player, "status-linked", Map.of("discord_username", name))));
        }));
    }

    private void unlink(CommandSender sender) {
        Player player = player(sender);
        if (player == null) {
            return;
        }
        plugin.links().unlink(player.getUniqueId()).whenComplete(forPlayer(player, "unlink", result -> {
            if (result instanceof UnlinkResult.Unlinked unlinked) {
                messages().send(player, "unlink-success");
                plugin.bot().unlinked(unlinked.account().discordId(), unlinked.account().minecraftName());
            } else {
                messages().send(player, "not-linked");
            }
        }));
    }

    private void broadcast(CommandSender sender, String[] words) {
        if (!allowed(sender, "discordlink.admin.broadcast")) {
            return;
        }
        if (words.length == 0) {
            sender.sendMessage(Messages.format("&7Usage: &f/discord broadcast <message>"));
            return;
        }
        JDA jda = plugin.bot().jda();
        if (jda == null) {
            messages().send(sender, "bot-offline");
            return;
        }
        sender.sendMessage(Messages.format("&7Sending the announcement..."));
        Broadcaster.send(jda, plugin.settings(), plugin.links(), String.join(" ", words))
                .whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.getLogger().log(Level.SEVERE, "The announcement could not be sent", error);
                        messages().send(sender, "error");
                        return;
                    }
                    String channel = plugin.settings().broadcast().channel()
                            ? (result.posted() ? ", posted in the channel" : ", but the channel post failed")
                            : "";
                    sender.sendMessage(Messages.format("&aAnnouncement sent: &f" + result.dms() + " &aDM(s)" + channel + "."));
                }));
    }

    private void reload(CommandSender sender) {
        if (!allowed(sender, "discordlink.admin.reload")) {
            return;
        }
        List<String> problems = plugin.reload();
        sender.sendMessage(Messages.format("&aConfiguration reloaded. &7Bot and database settings apply after a restart."));
        if (!problems.isEmpty()) {
            sender.sendMessage(Messages.format("&e" + problems.size() + " problem(s) in config.yml; see the console."));
        }
    }

    private void notifyPunish(CommandSender sender, String[] args) {
        if (!allowed(sender, "discordlink.admin.punish")) {
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Messages.format("&7Usage: &f/discord notifypunish <player> <reason>"));
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null) {
            messages().send(sender, "player-not-found");
            return;
        }
        punishments.notify(target.getUniqueId(), String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        sender.sendMessage(Messages.format("&aIf " + target.getName() + " is linked, they will get a Discord DM."));
    }

    static String duration(long totalSeconds) {
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return minutes > 0 ? minutes + "m " + seconds + "s" : seconds + "s";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equals("discord")) {
            return List.of();
        }
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(sub -> sub.startsWith(typed)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("notifypunish") && sender.hasPermission("discordlink.admin.punish")) {
            return null;
        }
        return List.of();
    }
}
