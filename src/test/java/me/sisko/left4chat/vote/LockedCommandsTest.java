package me.sisko.left4chat.vote;

import static me.sisko.left4chat.vote.Fakes.fake;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.junit.jupiter.api.Test;

class LockedCommandsTest {

    private static final String STYLE = "Get Patron for multicolor and bold names. [Vote] [Patron]";

    private final Set<String> perms = new HashSet<>();
    private final Server server = Fakes.server(Map.of("craft", "workbench", "wb", "workbench",
            "ec", "enderchest", "nick", "nick", "nicky:nick", "nick", "plot", "plots", "home", "home"));
    private final List<String> told = new ArrayList<>();
    private final Player player = fake(Player.class, Map.of("getServer", a -> server,
            "hasPermission", a -> perms.contains(a[0]),
            "sendMessage", a -> told.add(PlainTextComponentSerializer.plainText().serialize((Component) a[0]))));

    /** What the player is told in place of the command, or null if it runs. */
    private String type(LockedCommands commands, String command) {
        told.clear();
        var event = new PlayerCommandPreprocessEvent(player, command, new HashSet<>());
        commands.onCommand(event);
        assertEquals(event.isCancelled(), !told.isEmpty());
        return told.isEmpty() ? null : told.getFirst();
    }

    @Test
    void saysWhatUnlocksIt() {
        var survival = new LockedCommands(() -> true, true, false);
        assertEquals("Vote to reach a 7-day streak for /craft. [Vote] [Patron]", type(survival, "/WB"));
        assertEquals("Vote to reach a 7-day streak for /ec. [Vote] [Patron]", type(survival, "/ec"));
        assertEquals("Vote to reach a 28-day streak for /nick. [Vote] [Patron]", type(survival, "/nick &aRosie"));

        perms.addAll(Set.of("essentials.workbench", "essentials.enderchest", "nicky.set"));
        for (String command : List.of("/craft", "/ec", "/nick Rosie", "/nick", "/home", "/plot auto", "/nonsense", "/")) {
            assertNull(type(survival, command), command);
        }
    }

    @Test
    void onlyWhereAStreakUnlocksIt() {
        var hub = new LockedCommands(() -> true, false, false);
        assertNull(type(hub, "/craft"));
        assertEquals("Vote to reach a 28-day streak for /nick. [Vote] [Patron]", type(hub, "/nicky:nick Rosie"));

        var off = new LockedCommands(() -> false, true, true);
        assertNull(type(off, "/craft"));
        assertNull(type(off, "/nick Rosie"));
    }

    @Test
    void staffCanNickOthersWithoutTheirOwn() {
        var hub = new LockedCommands(() -> true, false, false);
        String own = "Vote to reach a 28-day streak for /nick. [Vote] [Patron]";
        assertEquals(own, type(hub, "/nick Steve Rosie"));
        perms.add("nicky.set.other");
        assertNull(type(hub, "/nick Steve Rosie"));
        assertEquals(own, type(hub, "/nick Rosie"));
    }

    @Test
    void aStreakGetsOneOfTheSixteenColors() {
        // What nicky.set and nicky.color.normal give.
        perms.addAll(Set.of("nicky.set", "nicky.color.a", "nicky.color.c"));
        var hub = new LockedCommands(() -> true, false, false);
        for (String fine : List.of("Rosie", "&aRosie", "&aRo&Asie", "&a&&cRosie", "R&zosie")) {
            assertNull(type(hub, "/nick " + fine), fine);
        }
        for (String patron : List.of("&#ff0000Rosie", "&!rainbowRosie", "&lRosie", "&a&LRosie", "&aRo&csie", "&&&lRosie")) {
            assertEquals(STYLE, type(hub, "/nick " + patron), patron);
        }
    }

    @Test
    void patronsKeepEveryStyle() {
        Set<String> patron = Set.of("nicky.color.hex", "nicky.color.l");
        assertFalse(LockedCommands.patronStyle("&#ff0000R&los&cie", patron::contains));
        assertTrue(LockedCommands.patronStyle("&#ff0000R&los&kie", patron::contains));
    }
}
