package me.sisko.left4chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class Left4ChatConfigTest {

    private static YamlConfiguration read(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Left4ChatConfigTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
    }

    @Test
    void messagesComeFromTheJar() throws Exception {
        YamlConfiguration config = read("config.yml");
        config.set("messages.discord-invite", "discord.left4craft.org"); // what the servers still have

        var messages = Left4ChatConfig.from(config, read("messages.yml")).messages();
        for (var message : Left4ChatConfig.Messages.class.getRecordComponents()) {
            assertNotNull(message.getAccessor().invoke(messages), message.getName());
        }
        assertEquals("&#7289DA[Discord&fSync&#7289DA] Join here: &b&ndiscord.left4craft.com",
                messages.discordInvite());
    }
}
