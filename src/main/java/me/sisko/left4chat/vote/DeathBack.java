package me.sisko.left4chat.vote;

import java.util.function.BooleanSupplier;

import me.sisko.left4chat.integration.EssentialsHook;
import net.ess3.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * {@code /back} is EssentialsX's: it goes to where the last teleport was from, or
 * to a death since then if the player had the perk when they died. This lets a
 * vote after the death count too.
 */
public class DeathBack implements Listener {

    static final String PERK = "essentials.back.ondeath";

    /** Died without the perk, and hasn't teleported since. The server itself keeps the spot. */
    static final NamespacedKey DIED = new NamespacedKey("left4chat", "died_without_back");

    private final BooleanSupplier streaksOn;

    public DeathBack(BooleanSupplier streaksOn) {
        this.streaksOn = streaksOn;
    }

    /** With the perk, EssentialsX saves the spot and tells them. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        if (!streaksOn.getAsBoolean() || player.hasPermission(PERK) || !canGoBack(player)) {
            player.getPersistentDataContainer().remove(DIED);
            return;
        }
        player.getPersistentDataContainer().set(DIED, PersistentDataType.BOOLEAN, true);
        player.sendMessage(Prompts.vote("You died. Vote to unlock /back to your death location."));
    }

    private static boolean canGoBack(Player player) {
        World world = player.getWorld();
        boolean fellIntoVoid = player.getY() < world.getMinHeight();
        // EssentialsX looks for a safe place above the lava, which can be the roof.
        boolean netherLava = world.getEnvironment() == World.Environment.NETHER && player.isInLava();
        return !fellIntoVoid && !netherLava
                && player.hasPermission("essentials.back")
                && player.hasPermission("essentials.back.into." + world.getName());
    }

    /** Runs just before EssentialsX handles the command. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!player.getPersistentDataContainer().has(DIED) || !player.hasPermission(PERK)) {
            return;
        }
        String[] words = event.getMessage().substring(1).trim().split("\\s+");
        if (LockedCommands.name(player.getServer(), words[0]).equals("back")
                && (words.length == 1 || !player.hasPermission("essentials.back.others"))) {
            setSpot(player, player.getLastDeathLocation());
        }
    }

    /** EssentialsX says this right before it replaces the spot, for /back too. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PreTeleportEvent event) {
        teleported(event.getTeleportee().getBase());
    }

    void teleported(Player player) {
        player.getPersistentDataContainer().remove(DIED);
    }

    void setSpot(Player player, Location spot) {
        EssentialsHook.setBackSpot(player, spot);
    }
}
