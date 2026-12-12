package com.cuffcl.discordlink.config;

import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;

/** In-game messages from the {@code messages} section of config.yml, written with {@code &} colour codes. */
public final class Messages {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private static final Map<String, String> DEFAULTS = Map.ofEntries(
            Map.entry("already-linked", "&cYou are already linked to &f%discord_username%&c."),
            Map.entry("not-linked", "&cYou are not linked to a Discord account."),
            Map.entry("link-generated", "&aYour link code is &e%code%&a. It expires in &e%minutes% minutes&a."),
            Map.entry("link-instructions", "&7Run &f/link %code% &7in our Discord server to finish linking."),
            Map.entry("link-cooldown", "&cPlease wait &e%time% &cbefore asking for a new code."),
            Map.entry("unlink-success", "&aYour Discord account has been unlinked."),
            Map.entry("status-linked", "&aLinked to &f%discord_username%&a."),
            Map.entry("status-not-linked", "&7Not linked. Run &f/link &7to get started."),
            Map.entry("gui-title", "Link your Discord account"),
            Map.entry("no-permission", "&cYou do not have permission to do that."),
            Map.entry("player-not-found", "&cThat player could not be found."),
            Map.entry("players-only", "&cThis command can only be used in-game."),
            Map.entry("bot-offline", "&cThe Discord bot is not connected."),
            Map.entry("error", "&cSomething went wrong. Please try again later."));

    private final ConfigurationSection section;

    public Messages(ConfigurationSection section) {
        this.section = section;
    }

    public String raw(String key) {
        String value = section == null ? null : section.getString(key);
        return value != null ? value : DEFAULTS.getOrDefault(key, key);
    }

    /** The message with {@code %name%} placeholders replaced. Placeholder values are inserted as plain text. */
    public Component get(String key, Map<String, String> placeholders) {
        return format(raw(key), placeholders);
    }

    public Component get(String key) {
        return get(key, Map.of());
    }

    public void send(CommandSender to, String key, Map<String, String> placeholders) {
        to.sendMessage(get(key, placeholders));
    }

    public void send(CommandSender to, String key) {
        send(to, key, Map.of());
    }

    public static Component format(String template, Map<String, String> placeholders) {
        // placeholders are replaced after parsing, so colour codes inside a Discord name stay plain text
        Component message = LEGACY.deserialize(template);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            message = message.replaceText(b -> b.matchLiteral("%" + entry.getKey() + "%").replacement(entry.getValue()));
        }
        return message;
    }

    public static Component format(String template) {
        return format(template, Map.of());
    }
}
