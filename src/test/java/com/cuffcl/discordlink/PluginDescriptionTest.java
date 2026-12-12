package com.cuffcl.discordlink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class PluginDescriptionTest {

    private static YamlConfiguration load(String resource) throws Exception {
        try (var in = PluginDescriptionTest.class.getResourceAsStream(resource)) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test
    void pluginYmlCarriesTheBuiltVersion() throws Exception {
        String version = load("/plugin.yml").getString("version");
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+(-[A-Za-z0-9.]+)?"), "unfiltered version: " + version);
    }

    @Test
    void pluginYmlPointsAtTheMainClass() throws Exception {
        assertEquals(DiscordLinkPlugin.class.getName(), load("/plugin.yml").getString("main"));
    }
}
