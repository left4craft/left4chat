package me.sisko.left4chat.integration;

import java.math.BigDecimal;
import java.util.Locale;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.User;
import com.earth2me.essentials.api.Economy;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * What we need from EssentialsX. Hub doesn't have it, so only touch this class
 * where it is running.
 */
public final class EssentialsHook {

    private EssentialsHook() {
    }

    private static User user(Player player) {
        return JavaPlugin.getPlugin(Essentials.class).getUser(player);
    }

    /**
     * Adds to a player's balance, without telling them. Main thread only.
     *
     * @param player  the player
     * @param dollars how much
     * @throws Exception if EssentialsX refused
     */
    public static void giveMoney(Player player, int dollars) throws Exception {
        Economy.add(player.getUniqueId(), BigDecimal.valueOf(dollars));
    }

    /**
     * Changes where {@code /back} goes.
     *
     * @param player the player
     * @param spot   the spot. Null changes nothing
     */
    public static void setBackSpot(Player player, Location spot) {
        user(player).setLastLocation(spot);
    }

    /**
     * Whether a {@code /sethome} is about to fail because the player has too
     * many homes, although the patron limit would allow another one. Reads the
     * arguments the way EssentialsX does.
     *
     * @param player the player
     * @param args   what they typed after {@code /sethome}
     * @return the patron limit, or 0 if this isn't the case
     */
    public static int homeLimit(Player player, String[] args) {
        User user = user(player);
        var settings = JavaPlugin.getPlugin(Essentials.class).getSettings();
        int allowed = settings.getHomeLimit(user);
        int patron = settings.getHomeLimit("patron");
        int used = user.getHomes().size();

        String[] name = args.length > 0 && args[0].contains(":") ? args[0].split(":") : args;
        if (name.length > 1 && user.isAuthorized("essentials.sethome.others")) {
            return 0; // somebody else's home
        }
        String home = name.length == 0 ? "home" : name[name.length < 2 ? 0 : 1].toLowerCase(Locale.ENGLISH);

        boolean refused = used >= allowed
                && !user.getHomes().contains(home)
                && !user.isAuthorized("essentials.sethome.multiple.unlimited");
        return refused && allowed < patron ? patron : 0;
    }
}
