package me.sisko.left4chat.sql;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import java.util.UUID;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;

class DiscordLinkRepositoryTest {

    @Test
    void unreachableDatabaseFailsTheQueryNotTheStart() {
        // Nothing listens on port 1.
        var settings = new DiscordLinkRepository.Settings(
                "127.0.0.1", 1, "test", "test", "", "disable", 1, "discord_users");

        try (var links = new DiscordLinkRepository(Logger.getAnonymousLogger(), settings)) {
            assertThrows(SQLException.class, () -> links.link(UUID.randomUUID(), 1L));
        }
    }
}
