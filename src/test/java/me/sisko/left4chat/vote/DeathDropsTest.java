package me.sisko.left4chat.vote;

import static me.sisko.left4chat.vote.Fakes.fake;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.junit.jupiter.api.Test;

/** The despawn loop below copies ItemEntity in Paper 26.3: age counts up, a cancelled despawn sets it to 0. */
class DeathDropsTest {
    final DeathDrops hook = new DeathDrops();
    int tick = 10;
    final World world = fake(World.class, Map.of("equals", a -> true));
    final Server server = fake(Server.class, Map.of("getCurrentTick", a -> tick));
    final Player player = fake(Player.class, Map.of("getServer", a -> server, "getLocation", a -> new Location(world, 0, 64, 0)));

    class Drop {
        final Map<Object, Object> pdc = new HashMap<>();
        int age, lived;
        Location at;
        final PersistentDataContainer box = fake(PersistentDataContainer.class, Map.of("get", a -> pdc.get(a[0]), "set", a -> pdc.put(a[0], a[2])));
        final Item item = fake(Item.class, Map.of("getServer", a -> server, "getWorld", a -> world,
                "getLocation", a -> at, "getPersistentDataContainer", a -> box,
                "getTicksLived", a -> lived, "setTicksLived", a -> age = lived = (int) a[0]));

        Drop(double x) { at = new Location(world, x, 65.3, 0); hook.onSpawn(new ItemSpawnEvent(item)); }

        /** Ticks until gone. A chunk that unloads saves both counters. */
        int life(int rate) {
            for (int t = 1; ; t++) {
                age++; lived++;
                if (age >= rate) {
                    ItemDespawnEvent event = new ItemDespawnEvent(item, item.getLocation());
                    hook.onDespawn(event);
                    if (!event.isCancelled()) return t;
                    age = 0;
                }
            }
        }
    }

    void die() {
        hook.onDeath(new PlayerDeathEvent(player, fake(DamageSource.class, Map.of()), new ArrayList<>(), 0, Component.empty(), true));
    }

    @Test
    void deathDropLastsFifteenMinutes() {
        die();
        assertEquals(18000, new Drop(0).life(6000));
    }

    @Test
    void cobblestoneToo() {
        die();
        assertEquals(18000, new Drop(0).life(300), 100);
    }

    @Test
    void otherItemsKeepFiveMinutes() {
        assertEquals(6000, new Drop(0).life(6000)); // no death at all
        die();
        assertEquals(6000, new Drop(9).life(6000)); // same tick, somewhere else
        tick++;
        assertEquals(6000, new Drop(0).life(6000)); // same place, a tick later
    }

    @Test
    void aMergedStackLastsAsLongAsTheLongerOne() {
        Drop old = new Drop(0);
        old.age = old.lived = 2000;
        die();
        Drop dropped = new Drop(0);
        dropped.age = dropped.lived = 500;
        hook.onMerge(new ItemMergeEvent(dropped.item, old.item));
        old.age = 500; // the server keeps the younger age
        assertEquals(17500, old.life(6000), 100);

        Drop other = new Drop(9);
        hook.onMerge(new ItemMergeEvent(other.item, dropped.item));
        assertEquals(17500, dropped.life(6000), 100);
    }
}
