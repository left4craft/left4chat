package me.sisko.left4chat.vote;

import static me.sisko.left4chat.vote.Fakes.fake;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.persistence.PersistentDataContainer;
import org.junit.jupiter.api.Test;

/** Runs the real listener against stand-in players. */
class DeathBackTest {

    private static final String DIED = "You died. Vote to unlock /back to your death location. [Vote]";

    private final Set<String> perms = new HashSet<>(Set.of("essentials.back", "essentials.back.into.survival"));
    private final List<String> told = new ArrayList<>();
    private final Map<Object, Object> data = new HashMap<>();
    private final UUID uuid = UUID.randomUUID();
    private World.Environment environment = World.Environment.NORMAL;
    private boolean inLava;
    private boolean streaksOn = true;
    private double y = 64;
    private Location lastDeath;
    private Location back;

    private final World world = fake(World.class, Map.of("getMinHeight", a -> -64, "getName", a -> "survival",
            "getEnvironment", a -> environment));
    private final Server server = Fakes.server(Map.of(
            "back", "back", "return", "back", "essentials:back", "back", "home", "home"));
    private final PersistentDataContainer box = fake(PersistentDataContainer.class, Map.of(
            "get", a -> data.get(a[0]), "set", a -> data.put(a[0], a[2]), "remove", a -> data.remove(a[0]), "has", a -> data.containsKey(a[0])));
    private final Player player = fake(Player.class, Map.of(
            "getUniqueId", a -> uuid, "getY", a -> y, "getWorld", a -> world, "getServer", a -> server,
            "isInLava", a -> inLava, "getPersistentDataContainer", a -> box, "getLastDeathLocation", a -> lastDeath,
            "hasPermission", a -> perms.contains(a[0]),
            "sendMessage", a -> told.add(PlainTextComponentSerializer.plainText().serialize((Component) a[0]))));

    private final DeathBack hook = new DeathBack(() -> streaksOn) {
        @Override
        void setSpot(Player player, Location spot) {
            back = spot;
        }
    };

    private void die(int x) {
        hook.onDeath(new PlayerDeathEvent(player, fake(DamageSource.class, Map.of()), new ArrayList<>(), 0,
                Component.empty(), true));
        lastDeath = new Location(world, x, y, 0);
        if (perms.contains(DeathBack.PERK)) {
            back = lastDeath; // EssentialsX does this
        }
    }

    /** Returns whether EssentialsX gets to see the command. */
    private boolean type(String command) {
        var event = new PlayerCommandPreprocessEvent(player, command, new HashSet<>());
        hook.onCommand(event);
        return !event.isCancelled();
    }

    private void teleport() {
        hook.onTeleport(new PlayerTeleportEvent(player, new Location(world, 0, 64, 0),
                new Location(world, 1, 64, 0), TeleportCause.COMMAND));
    }

    private void vote() {
        perms.add(DeathBack.PERK);
    }

    private void home() {
        back = new Location(world, 999, 70, 0);
    }

    private void assertBackGoesTo(int x) {
        assertTrue(type("/back"));
        assertEquals(x, back.getBlockX());
    }

    @Test
    void voteAfterDeath() {
        die(5);
        assertEquals(List.of(DIED), told);
        vote();
        assertBackGoesTo(5);
    }

    @Test
    void anyTeleportSinceTheDeathReplacesIt() {
        for (String command : List.of("/home", "/back")) {
            for (boolean voteFirst : new boolean[] {true, false}) {
                perms.remove(DeathBack.PERK);
                die(5);
                if (voteFirst) {
                    vote();
                }
                type(command);
                teleport();
                home();
                vote();
                assertBackGoesTo(999);
            }
        }
    }

    @Test
    void withoutAVoteBackIsLeftAlone() {
        home();
        die(5);
        assertBackGoesTo(999);
        assertEquals(List.of(DIED), told);
    }

    @Test
    void cancelledBackDoesNotSpendIt() {
        die(5);
        vote();
        assertBackGoesTo(5); // and then they moved
        assertBackGoesTo(5);
        teleport();
        home();
        assertBackGoesTo(999);
    }

    @Test
    void onlyOnce() {
        die(5);
        vote();
        assertBackGoesTo(5);
        teleport();
        home();
        assertBackGoesTo(999);
    }

    @Test
    void latestDeathCounts() {
        die(5);
        die(6);
        vote();
        type("/return");
        assertEquals(6, back.getBlockX());
    }

    @Test
    void deathWithThePerkReplacesOneWithout() {
        die(5);
        vote();
        die(7);
        assertEquals(List.of(DIED), told);
        home();
        assertBackGoesTo(999);
    }

    @Test
    void notOfferedWhereItCannotGo() {
        y = -70;
        die(5);
        y = 64;
        inLava = true;
        environment = World.Environment.NETHER;
        die(5);
        inLava = false;
        perms.remove("essentials.back.into.survival");
        die(5);
        assertTrue(told.isEmpty());

        vote();
        type("/back");
        assertNull(back);
    }

    @Test
    void lavaElsewhereAndOtherDeathsInTheNetherAreFine() {
        inLava = true;
        die(5);
        inLava = false;
        environment = World.Environment.NETHER;
        die(5);
        assertEquals(List.of(DIED, DIED), told);
    }

    @Test
    void silentWhileStreaksAreOff() {
        streaksOn = false;
        die(5);
        assertTrue(told.isEmpty());
    }

    @Test
    void readsTheCommandLikeEssentials() {
        die(5);
        vote();
        type("/home");
        type("/");
        assertNull(back);
        perms.add("essentials.back.others");
        type("/back Rosie");
        assertNull(back);
        perms.remove("essentials.back.others");
        type("/essentials:back Rosie");
        assertEquals(5, back.getBlockX());
    }
}
