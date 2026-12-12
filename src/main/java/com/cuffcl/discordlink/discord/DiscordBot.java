package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.integration.BedrockSupport;
import com.cuffcl.discordlink.link.LinkService;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.exceptions.InvalidTokenException;
import net.dv8tion.jda.api.requests.GatewayIntent;

/**
 * The embedded Discord bot. It connects on its own thread so a slow or unreachable Discord never holds up server
 * startup, and it asks for no gateway intents: slash commands arrive as interactions, and members are looked up
 * over REST when needed. No privileged intent has to be enabled in the Developer Portal.
 */
public final class DiscordBot {

    private static final String UNKNOWN_USER = "your Discord account";

    private final Supplier<Settings> settings;
    private final Logger logger;
    private final MemberSync members;
    private final SlashCommands commands;
    /** Set as soon as JDA exists, so {@link #stop()} can also end a connection that is still starting. */
    private volatile JDA connection;
    /** Set once the bot is ready and its commands are registered. */
    private volatile JDA jda;
    private volatile boolean stopping;

    public DiscordBot(Supplier<Settings> settings, LinkService links, BedrockSupport bedrock, Logger logger) {
        this.settings = settings;
        this.logger = logger;
        this.members = new MemberSync(settings, logger);
        this.commands = new SlashCommands(settings, links, members, bedrock, logger);
    }

    /** Starts connecting in the background. Does nothing when the token or server id is missing. */
    public void start() {
        Settings.Discord discord = settings.get().discord();
        if (!discord.configured()) {
            return;
        }
        Thread thread = new Thread(() -> connect(discord), "DiscordLink-Connect");
        thread.setDaemon(true);
        thread.start();
    }

    private void connect(Settings.Discord discord) {
        JDA connecting;
        try {
            connecting = JDABuilder.createLight(discord.token(), EnumSet.noneOf(GatewayIntent.class))
                    .addEventListeners(commands)
                    .build();
        } catch (InvalidTokenException | IllegalArgumentException e) {
            logger.severe("Discord rejected the bot token: " + e.getMessage() + ". Check discord.bot-token.");
            return;
        }
        connection = connecting;
        if (stopping) {
            connecting.shutdownNow();
            return;
        }
        try {
            connecting.awaitReady();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            connecting.shutdownNow();
            return;
        } catch (IllegalStateException e) {
            if (!stopping) {
                logger.log(Level.SEVERE, "The Discord bot could not connect", e);
            }
            return;
        }
        Guild guild = connecting.getGuildById(discord.guildId());
        if (guild == null) {
            logger.severe("The bot is not a member of the Discord server " + discord.guildId()
                    + " (discord.guild-id). Invite it with the bot and applications.commands scopes.");
            connecting.shutdown();
            return;
        }
        guild.updateCommands().addCommands(SlashCommands.definitions()).queue(
                done -> logger.info("Discord commands registered in " + guild.getName()),
                error -> logger.log(Level.SEVERE, "Could not register the Discord commands", error));
        jda = connecting;
        logger.info("Connected to Discord as " + connecting.getSelfUser().getName());
    }

    /** The connected bot, or null while it is offline or still connecting. */
    public JDA jda() {
        return jda;
    }

    /** The Discord username for display in game; a neutral label when the bot is offline or the user is gone. */
    public CompletableFuture<String> username(String discordId) {
        JDA current = jda;
        if (current == null) {
            return CompletableFuture.completedFuture(UNKNOWN_USER);
        }
        return current.retrieveUserById(discordId).submit()
                .thenApply(User::getName)
                .exceptionally(error -> UNKNOWN_USER);
    }

    public void unlinked(String discordId, String minecraftName) {
        members.unlinked(jda, discordId, minecraftName);
    }

    public void renamed(String discordId, String newName) {
        members.renamed(jda, discordId, newName);
    }

    public void stop() {
        stopping = true;
        JDA current = connection;
        jda = null;
        connection = null;
        if (current == null) {
            return;
        }
        current.shutdown();
        try {
            if (!current.awaitShutdown(10, TimeUnit.SECONDS)) {
                current.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            current.shutdownNow();
        }
    }
}
