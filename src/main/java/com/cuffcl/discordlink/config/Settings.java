package com.cuffcl.discordlink.config;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;

/**
 * Everything read from config.yml, validated once. Invalid values are reported in {@link #problems()} and replaced
 * by their defaults, so the rest of the plugin never sees an out-of-range number or a malformed id.
 *
 * <p>Keys renamed since 1.0 are still read when the new key is absent.
 */
public record Settings(
        Database database,
        Discord discord,
        Link link,
        Broadcast broadcast,
        Branding branding,
        Punishment punishment,
        Welcome welcome,
        List<String> problems) {

    public static final String TOKEN_ENV = "DISCORDLINK_BOT_TOKEN";

    private static final Pattern SNOWFLAKE = Pattern.compile("\\d{17,20}");

    public record Database(String type, String sqliteFile, String host, int port, String name, String username,
                           String password, boolean useSsl, String properties) {
        public boolean mysql() {
            return "mysql".equals(type);
        }
    }

    public record Discord(String token, String guildId, String verifiedRoleId, String inviteUrl, boolean nicknameSync,
                          boolean dmOnLink) {
        public boolean configured() {
            return !token.isEmpty() && !guildId.isEmpty();
        }
    }

    public record Link(int codeLength, int codeExpiryMinutes, int newCodeCooldownSeconds, int maxFailedAttempts,
                       int failedAttemptWindowMinutes) {
    }

    public enum BroadcastMode { DM, CHANNEL, BOTH }

    public record Broadcast(BroadcastMode mode, String channelId, String pingRoleId, boolean notificationsDefault) {
        public boolean dm() {
            return mode != BroadcastMode.CHANNEL;
        }

        public boolean channel() {
            return mode != BroadcastMode.DM;
        }
    }

    public record Branding(String name, Color color, String broadcastTitle) {
    }

    public record Punishment(boolean dmEnabled, String message) {
    }

    public record Field(String name, String value, boolean inline) {
    }

    public record Welcome(boolean enabled, String title, String description, List<Field> fields) {
    }

    public static Settings from(ConfigurationSection root) {
        Reader r = new Reader(root);

        String type = r.choice("database.type", "sqlite", List.of("sqlite", "mysql"));
        Database database = new Database(
                type,
                r.string("database.sqlite.file", "linkdata.db"),
                r.string("database.mysql.host", "localhost"),
                r.integer("database.mysql.port", 3306, 1, 65535),
                r.string("database.mysql.database", "discordlink"),
                r.string("database.mysql.username", "discordlink"),
                r.string("database.mysql.password", ""),
                r.bool("database.mysql.use-ssl", r.bool("database.mysql.useSSL", true)),
                r.string("database.mysql.properties", ""));

        String envToken = System.getenv(TOKEN_ENV);
        String token = envToken != null && !envToken.isBlank() ? envToken.trim() : r.secret("discord.bot-token");
        Discord discord = new Discord(
                token,
                r.snowflake("discord.guild-id"),
                r.snowflake("discord.verified-role-id"),
                r.url("discord.invite-url"),
                r.bool("discord.nickname-sync", r.bool("discord.update-nickname-on-link", true)),
                r.bool("discord.dm-on-link", r.bool("discord.send-dm-on-link", true)));
        if (discord.token().isEmpty()) {
            r.problems.add("discord.bot-token is empty (and " + TOKEN_ENV + " is not set); the Discord bot stays offline");
        } else if (discord.guildId().isEmpty()) {
            r.problems.add("discord.guild-id is empty; the Discord bot stays offline");
        }

        Link link = new Link(
                r.integer("link.code-length", 6, 6, 12),
                r.integer("link.code-expiry-minutes", 5, 1, 60),
                r.integer("link.new-code-cooldown-seconds", r.integer("link.regenerate-cooldown-seconds", 30, 0, 3600), 0, 3600),
                r.integer("link.max-failed-attempts", 5, 1, 100),
                r.integer("link.failed-attempt-window-minutes", 15, 1, 1440));

        // 1.0 used "role" for the channel post with a role ping
        String rawMode = r.string("broadcast.mode", "dm").trim().toLowerCase(Locale.ROOT);
        BroadcastMode mode = switch (rawMode) {
            case "dm" -> BroadcastMode.DM;
            case "channel", "role" -> BroadcastMode.CHANNEL;
            case "both" -> BroadcastMode.BOTH;
            default -> {
                r.problems.add("broadcast.mode '" + rawMode + "' is not dm, channel or both; using dm");
                yield BroadcastMode.DM;
            }
        };
        Broadcast broadcast = new Broadcast(mode,
                r.snowflake("broadcast.channel-id", "discord.announcement-channel-id"),
                r.snowflake("broadcast.ping-role-id", "discord.announcement-role-id"),
                r.bool("broadcast.notifications-default", false));
        if (broadcast.channel() && broadcast.channelId().isEmpty()) {
            r.problems.add("broadcast.mode needs broadcast.channel-id for channel posts");
        }

        Branding branding = new Branding(
                r.string("branding.name", "Minecraft Server"),
                r.color("branding.color", new Color(0x00C2FF)),
                r.string("branding.broadcast-title", "Announcement"));

        Punishment punishment = new Punishment(
                r.bool("punishment.dm-enabled", true),
                r.string("punishment.message", "You received a punishment on our server for: %category%\nTime: %time%"));

        Welcome welcome = new Welcome(
                r.bool("welcome-message.enabled", true),
                r.string("welcome-message.title", "Welcome!"),
                r.string("welcome-message.description", "Your accounts are linked. Here is everything you need to get started."),
                welcomeFields(r));

        return new Settings(database, discord, link, broadcast, branding, punishment, welcome, List.copyOf(r.problems));
    }

    private static List<Field> welcomeFields(Reader r) {
        List<Field> fields = new ArrayList<>();
        List<Map<?, ?>> configured = r.set("welcome-message.fields") ? r.root.getMapList("welcome-message.fields") : List.of();
        for (Map<?, ?> entry : configured) {
            String name = asString(entry.get("name"));
            String value = asString(entry.get("value"));
            if (name.isEmpty() || value.isEmpty()) {
                r.problems.add("welcome-message.fields: every entry needs a name and a value; skipped one");
                continue;
            }
            fields.add(new Field(name, value, !Boolean.FALSE.equals(entry.get("inline"))));
        }
        if (configured.isEmpty()) {
            // the fixed fields of 1.0
            legacyField(r, fields, "Website", "welcome-message.website-url", Settings::link);
            legacyField(r, fields, "Guide", "welcome-message.lands-guide-url", Settings::link);
            legacyField(r, fields, "World map", "welcome-message.world-map-url", Settings::link);
            legacyField(r, fields, "Java address", "welcome-message.java-ip", v -> "`" + v + "`");
            legacyField(r, fields, "Bedrock address", "welcome-message.bedrock-ip", v -> "`" + v + "`");
            legacyField(r, fields, "Store", "welcome-message.store-url", Settings::link);
        }
        return List.copyOf(fields);
    }

    private static void legacyField(Reader r, List<Field> fields, String name, String path, Function<String, String> format) {
        String value = r.string(path, "").trim();
        if (!value.isEmpty()) {
            fields.add(new Field(name, format.apply(value), true));
        }
    }

    /** Markdown link with the scheme and trailing slash removed from the visible text. */
    public static String link(String url) {
        String shown = url.replaceFirst("^https?://", "");
        if (shown.endsWith("/")) {
            shown = shown.substring(0, shown.length() - 1);
        }
        return "[" + shown + "](" + url + ")";
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static final class Reader {
        final ConfigurationSection root;
        final List<String> problems = new ArrayList<>();

        Reader(ConfigurationSection root) {
            this.root = root;
        }

        /**
         * Whether the server's file sets the key. Bukkit also answers from the defaults bundled in the jar, which
         * would hide the keys of older config files that are read as fallbacks.
         */
        boolean set(String path) {
            return root.contains(path, true);
        }

        String string(String path, String fallback) {
            String value = set(path) ? root.getString(path) : null;
            return value == null ? fallback : value;
        }

        boolean bool(String path, boolean fallback) {
            return set(path) && root.isBoolean(path) ? root.getBoolean(path) : fallback;
        }

        int integer(String path, int fallback, int min, int max) {
            if (!set(path)) {
                return fallback;
            }
            if (!root.isInt(path) || root.getInt(path) < min || root.getInt(path) > max) {
                problems.add(path + " must be a whole number from " + min + " to " + max + "; using " + fallback);
                return fallback;
            }
            return root.getInt(path);
        }

        String choice(String path, String fallback, List<String> allowed) {
            String value = string(path, fallback).trim().toLowerCase(Locale.ROOT);
            if (!allowed.contains(value)) {
                problems.add(path + " '" + value + "' is not one of " + allowed + "; using " + fallback);
                return fallback;
            }
            return value;
        }

        /** Empty for missing values and for the placeholders shipped with 1.0 ("YOUR_..._HERE"). */
        String secret(String path) {
            String value = string(path, "").trim();
            return value.startsWith("YOUR_") ? "" : value;
        }

        String snowflake(String path, String... legacyPaths) {
            String used = path;
            String value = secret(path);
            for (int i = 0; value.isEmpty() && i < legacyPaths.length; i++) {
                used = legacyPaths[i];
                value = secret(used);
            }
            if (!value.isEmpty() && !SNOWFLAKE.matcher(value).matches()) {
                problems.add(used + " '" + value + "' is not a Discord id (17 to 20 digits); ignored");
                return "";
            }
            return value;
        }

        String url(String path) {
            String value = string(path, "").trim();
            if (!value.isEmpty() && !value.startsWith("https://") && !value.startsWith("http://")) {
                problems.add(path + " must start with https://; ignored");
                return "";
            }
            return value;
        }

        Color color(String path, Color fallback) {
            String value = string(path, "").trim();
            if (value.isEmpty()) {
                return fallback;
            }
            try {
                return new Color(Integer.parseInt(value.startsWith("#") ? value.substring(1) : value, 16));
            } catch (NumberFormatException e) {
                problems.add(path + " '" + value + "' is not a colour like #00C2FF; using the default");
                return fallback;
            }
        }
    }
}
