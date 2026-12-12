package com.cuffcl.discordlink.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class SettingsTest {

    private static YamlConfiguration bundled() throws Exception {
        try (var in = SettingsTest.class.getResourceAsStream("/config.yml")) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    /** A server's file with the bundled config.yml as defaults, the way Bukkit loads it. */
    private static YamlConfiguration server(String yaml) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        config.setDefaults(bundled());
        return config;
    }

    @Test
    void bundledConfigHasNoProblemsExceptTheMissingToken() throws Exception {
        Settings settings = Settings.from(bundled());

        assertEquals(1, settings.problems().size(), settings.problems().toString());
        assertTrue(settings.problems().get(0).contains("bot-token"));
        assertFalse(settings.discord().configured());
        assertEquals("sqlite", settings.database().type());
    }

    @Test
    void placeholdersFromOldConfigsCountAsEmpty() throws Exception {
        Settings settings = Settings.from(server("""
                discord:
                  bot-token: "YOUR_BOT_TOKEN_HERE"
                  guild-id: "YOUR_SERVER_ID_HERE"
                """));

        assertEquals("", settings.discord().token());
        assertEquals("", settings.discord().guildId());
    }

    @Test
    void oldKeysAreStillRead() throws Exception {
        Settings settings = Settings.from(server("""
                database:
                  mysql:
                    useSSL: false
                discord:
                  update-nickname-on-link: false
                  announcement-channel-id: "123456789012345678"
                link:
                  regenerate-cooldown-seconds: 600
                broadcast:
                  mode: role
                welcome-message:
                  website-url: "https://example.com/"
                  java-ip: "play.example.com"
                """));

        assertFalse(settings.database().useSsl());
        assertFalse(settings.discord().nicknameSync());
        assertEquals("123456789012345678", settings.broadcast().channelId());
        assertEquals(600, settings.link().newCodeCooldownSeconds());
        assertEquals(Settings.BroadcastMode.CHANNEL, settings.broadcast().mode());
        assertEquals(2, settings.welcome().fields().size());
        assertEquals("[example.com](https://example.com/)", settings.welcome().fields().get(0).value());
        assertEquals("`play.example.com`", settings.welcome().fields().get(1).value());
    }

    @Test
    void newKeysWinOverOldOnes() throws Exception {
        Settings settings = Settings.from(server("""
                link:
                  regenerate-cooldown-seconds: 600
                  new-code-cooldown-seconds: 45
                """));

        assertEquals(45, settings.link().newCodeCooldownSeconds());
    }

    @Test
    void invalidValuesFallBackAndAreReported() throws Exception {
        Settings settings = Settings.from(server("""
                discord:
                  guild-id: "not-an-id"
                  invite-url: "discord.gg/abc"
                link:
                  code-length: 3
                branding:
                  color: "blue"
                """));

        assertEquals("", settings.discord().guildId());
        assertEquals("", settings.discord().inviteUrl());
        assertEquals(6, settings.link().codeLength());
        assertEquals(0x00C2FF, settings.branding().color().getRGB() & 0xFFFFFF);
        String problems = String.join("\n", settings.problems());
        assertTrue(problems.contains("guild-id"));
        assertTrue(problems.contains("invite-url"));
        assertTrue(problems.contains("code-length"));
        assertTrue(problems.contains("branding.color"));
    }

    @Test
    void welcomeFieldsList() throws Exception {
        Settings settings = Settings.from(server("""
                welcome-message:
                  fields:
                    - name: Website
                      value: "[example.com](https://example.com)"
                    - name: Address
                      value: "`play.example.com`"
                      inline: false
                    - name: Missing value
                """));

        assertEquals(2, settings.welcome().fields().size());
        assertFalse(settings.welcome().fields().get(1).inline());
        assertTrue(String.join("\n", settings.problems()).contains("welcome-message.fields"));
    }

    @Test
    void messagePlaceholdersAreInsertedAsPlainText() {
        var message = Messages.format("&aLinked to &f%name%", Map.of("name", "&cEvil"));

        String plain = PlainTextComponentSerializer.plainText().serialize(message);

        assertEquals("Linked to &cEvil", plain);
    }
}
