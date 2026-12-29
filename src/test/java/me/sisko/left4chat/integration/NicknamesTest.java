package me.sisko.left4chat.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.UUID;

import io.loyloy.nicky.api.NicknameService;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class NicknamesTest {

    @Test
    void loadWaitsForStorageInsteadOfReadingTheEmptyCache() {
        Nicknames nicknames = new Nicknames(stored("&cRosie"), true);

        assertEquals("Steve", nicknames.plain(UUID.randomUUID(), "Steve"));
        assertEquals(Optional.of("Rosie"), nicknames.load(UUID.randomUUID(), "Steve"));
    }

    @Test
    void loadFallsBackToTheUsernameOnlyWhenThereIsNoNickname() {
        assertEquals(Optional.of("Steve"),
                new Nicknames(stored(null), true).load(UUID.randomUUID(), "Steve"));
        assertEquals(Optional.of("Steve"),
                new Nicknames(null, false).load(UUID.randomUUID(), "Steve"));
        // Nicky is installed but did not start, so nobody knows.
        assertEquals(Optional.empty(),
                new Nicknames(null, true).load(UUID.randomUUID(), "Steve"));
    }

    /** A service that has not cached anything yet, as during a join. */
    private static NicknameService stored(String nickname) {
        return new NicknameService() {
            @Override
            public Optional<String> rawNickname(UUID uuid) {
                return Optional.empty();
            }

            @Override
            public Optional<Component> nickname(UUID uuid) {
                return Optional.empty();
            }

            @Override
            public Optional<String> plainNickname(UUID uuid) {
                return Optional.empty();
            }

            @Override
            public Optional<String> loadNickname(UUID uuid) {
                return Optional.ofNullable(nickname);
            }
        };
    }
}
