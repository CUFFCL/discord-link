package com.cuffcl.discordlink;

import com.cuffcl.discordlink.api.DiscordLinkAPI;
import com.cuffcl.discordlink.config.Messages;
import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.discord.DiscordBot;
import com.cuffcl.discordlink.integration.BedrockSupport;
import com.cuffcl.discordlink.integration.PunishmentNotifier;
import com.cuffcl.discordlink.integration.VaultRanks;
import com.cuffcl.discordlink.link.LinkService;
import com.cuffcl.discordlink.minecraft.DiscordCommand;
import com.cuffcl.discordlink.minecraft.JoinListener;
import com.cuffcl.discordlink.minecraft.LinkMenu;
import com.cuffcl.discordlink.minecraft.ProfileCommand;
import com.cuffcl.discordlink.storage.Database;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.java.JavaPlugin;

public final class DiscordLinkPlugin extends JavaPlugin {

    private volatile Settings settings;
    private volatile Messages messages;
    private ExecutorService databaseThread;
    private Database database;
    private LinkService links;
    private DiscordBot bot;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        try {
            database = Database.open(settings.database(), getDataFolder().toPath(), getLogger());
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "The database could not be opened; DiscordLink is disabled", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        databaseThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "DiscordLink-Database");
            thread.setDaemon(true);
            return thread;
        });
        links = new LinkService(database, databaseThread, System::currentTimeMillis, settings);

        BedrockSupport bedrock = new BedrockSupport();
        bot = new DiscordBot(this::settings, links, bedrock, getLogger());
        bot.start();
        PunishmentNotifier punishments = new PunishmentNotifier(this::settings, links, bot, getLogger());
        DiscordLinkAPI.bind(punishments);

        DiscordCommand discord = new DiscordCommand(this, punishments);
        for (String name : List.of("discord", "link", "unlink", "discordbroadcast")) {
            register(name, discord);
        }
        register("profile", new ProfileCommand(this, new VaultRanks()));
        getServer().getPluginManager().registerEvents(new LinkMenu.Listener(this), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);
        getServer().getScheduler().runTaskTimerAsynchronously(this, () -> links.purge(), 20L * 60, 20L * 60);
    }

    @Override
    public void onDisable() {
        DiscordLinkAPI.bind(null);
        if (bot != null) {
            bot.stop();
        }
        if (databaseThread != null) {
            databaseThread.shutdown();
            try {
                if (!databaseThread.awaitTermination(10, TimeUnit.SECONDS)) {
                    getLogger().warning("Database work did not finish within 10 seconds");
                    databaseThread.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                databaseThread.shutdownNow();
            }
        }
        if (database != null) {
            database.close();
        }
    }

    /** Re-reads config.yml. Discord connection and database settings apply after a restart. */
    public List<String> reload() {
        reloadConfig();
        loadSettings();
        links.configure(settings);
        return settings.problems();
    }

    private void loadSettings() {
        settings = Settings.from(getConfig());
        messages = new Messages(getConfig().getConfigurationSection("messages"));
        settings.problems().forEach(problem -> getLogger().warning("config.yml: " + problem));
    }

    private void register(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            throw new IllegalStateException("Command " + name + " is missing from plugin.yml");
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /** Runs the task on the server thread, unless the plugin has been disabled in the meantime. */
    public void sync(Runnable task) {
        if (isEnabled()) {
            getServer().getScheduler().runTask(this, task);
        }
    }

    public Settings settings() {
        return settings;
    }

    public Messages messages() {
        return messages;
    }

    public LinkService links() {
        return links;
    }

    public DiscordBot bot() {
        return bot;
    }
}
