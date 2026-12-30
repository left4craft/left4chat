package me.sisko.left4chat.vote;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;

/** Items dropped by a dying player last 15 minutes instead of 5, so there is time to vote and use /back. */
public final class DeathDrops implements Listener {

    static final int LIFE_TICKS = 15 * 60 * 20;
    static final NamespacedKey LEFT = new NamespacedKey("left4chat", "death_drop_ticks_left");

    private int deathTick = -1;
    private Location deathSpot;

    /** The drops spawn straight after this event, in the same tick. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        deathTick = player.getServer().getCurrentTick();
        deathSpot = player.getLocation();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        if (item.getServer().getCurrentTick() == deathTick
                && item.getWorld().equals(deathSpot.getWorld())
                && item.getLocation().distanceSquared(deathSpot) < 9) {
            item.getPersistentDataContainer().set(LEFT, PersistentDataType.INTEGER, LIFE_TICKS);
        }
    }

    /** Only the target is left, and it lasts as long as the longer of the two. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        Item target = event.getTarget();
        int left = ticksLeft(event.getEntity());
        if (left > ticksLeft(target)) {
            target.getPersistentDataContainer().set(LEFT, PersistentDataType.INTEGER, left + target.getTicksLived());
        }
    }

    private static int ticksLeft(Item item) {
        Integer left = item.getPersistentDataContainer().get(LEFT, PersistentDataType.INTEGER);
        return left == null ? 0 : left - item.getTicksLived();
    }

    /** Cancelling makes the server start the item's age again from 0. The item itself is never replaced. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent event) {
        Item item = event.getEntity();
        int left = ticksLeft(item);
        if (left < 100) {
            return;
        }
        item.getPersistentDataContainer().set(LEFT, PersistentDataType.INTEGER, left);
        item.setTicksLived(1);
        event.setCancelled(true);
    }
}
