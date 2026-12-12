package com.cuffcl.discordlink.integration;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.discord.DiscordBot;
import com.cuffcl.discordlink.discord.Notices;
import com.cuffcl.discordlink.link.LinkService;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.dv8tion.jda.api.JDA;

/**
 * Sends a linked player a Discord DM when another plugin reports a punishment. Only a notice: nothing is changed
 * on Discord. Failures are logged at FINE and never reach the plugin that reported the punishment.
 */
public final class PunishmentNotifier {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").withZone(ZoneId.systemDefault());

    private final Supplier<Settings> settings;
    private final LinkService links;
    private final DiscordBot bot;
    private final Logger logger;

    public PunishmentNotifier(Supplier<Settings> settings, LinkService links, DiscordBot bot, Logger logger) {
        this.settings = settings;
        this.links = links;
        this.bot = bot;
        this.logger = logger;
    }

    /** Safe to call from any thread. */
    public void notify(UUID player, String category) {
        Settings current = settings.get();
        if (!current.punishment().dmEnabled()) {
            return;
        }
        links.byUuid(player).whenComplete((account, error) -> {
            JDA jda = bot.jda();
            if (error != null || account.isEmpty() || jda == null) {
                logger.fine("Punishment notice for " + player + " skipped: "
                        + (error != null ? error.getMessage() : account.isEmpty() ? "not linked" : "bot offline"));
                return;
            }
            String text = current.punishment().message()
                    .replace("%category%", category)
                    .replace("%time%", TIME.format(Instant.now()));
            Notices.dm(jda, account.get().discordId(), Notices.punishment(current, text),
                    failure -> logger.fine("Punishment notice for " + player + " not delivered: " + failure.getMessage()));
        });
    }
}
