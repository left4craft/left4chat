package me.sisko.left4chat.vote;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.sisko.left4chat.integration.EssentialsHook;
import me.sisko.left4chat.integration.PlotsHook;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

/**
 * Tells players how to unlock a command, in place of the "no permission" from the
 * plugin it belongs to. That plugin still decides about everything we let through.
 */
public final class LockedCommands implements Listener {

    /** A formatting code in a nickname. {@code &&} is an ampersand. */
    private static final Pattern CODE = Pattern.compile("&(&|[!#0-9a-fk-o])", Pattern.CASE_INSENSITIVE);

    private final BooleanSupplier streaksOn;
    private final boolean essentials;
    private final boolean plots;

    /**
     * @param streaksOn  whether players can have a streak yet
     * @param essentials whether this is Survival, where streaks unlock EssentialsX commands
     * @param plots      whether PlotSquared is running
     */
    public LockedCommands(BooleanSupplier streaksOn, boolean essentials, boolean plots) {
        this.streaksOn = streaksOn;
        this.essentials = essentials;
        this.plots = plots;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!streaksOn.getAsBoolean()) {
            return;
        }
        Player player = event.getPlayer();
        String[] words = event.getMessage().substring(1).trim().split("\\s+");
        Component text = locked(player, name(player.getServer(), words[0]), Arrays.copyOfRange(words, 1, words.length));
        if (text != null) {
            event.setCancelled(true);
            player.sendMessage(text);
        }
    }

    /** A command's own name, for any of its aliases. Empty if there is no such command. */
    static String name(Server server, String label) {
        Command command = server.getCommandMap().getCommand(label);
        return command == null ? "" : command.getName();
    }

    private Component locked(Player player, String command, String[] args) {
        return switch (command) {
            case "workbench" -> essentials && !player.hasPermission("essentials.workbench")
                    ? reach(7, "/craft") : null;
            case "enderchest" -> essentials && !player.hasPermission("essentials.enderchest")
                    ? reach(7, "/ec") : null;
            case "sethome" -> essentials ? limit(14, "homes", EssentialsHook.homeLimit(player, args)) : null;
            case "plots" -> plots ? limit(42, "plots", PlotsHook.plotLimit(player, args)) : null;
            case "nick" -> {
                if (args.length >= 2 && player.hasPermission("nicky.set.other")) {
                    yield null; // somebody else's nickname
                }
                if (!player.hasPermission("nicky.set")) {
                    yield reach(28, "/nick");
                }
                yield args.length == 1 && patronStyle(args[0], player::hasPermission)
                        ? Prompts.voteOrPatron("Get Patron for multicolor and bold names.") : null;
            }
            default -> null;
        };
    }

    private static Component reach(int days, String perk) {
        return Prompts.voteOrPatron("Vote to reach a " + days + "-day streak for " + perk + ".");
    }

    private static Component limit(int days, String what, int limit) {
        return limit == 0 ? null : reach(days, limit + " " + what);
    }

    /**
     * Whether a nickname has a style that this player can't use. A streak unlocks
     * one color for the whole name. Nicky checks each code by itself, so it would
     * allow several.
     */
    static boolean patronStyle(String nickname, Predicate<String> hasPermission) {
        Set<String> colors = new HashSet<>();
        Matcher codes = CODE.matcher(nickname);
        while (codes.find()) {
            String code = codes.group(1).toLowerCase(Locale.ROOT);
            if (code.matches("[k-o]") && !hasPermission.test("nicky.color." + code)) {
                return true;
            }
            if (code.matches("[!#0-9a-f]")) {
                colors.add(code);
            }
        }
        return (colors.contains("!") || colors.contains("#") || colors.size() > 1)
                && !hasPermission.test("nicky.color.hex");
    }
}
