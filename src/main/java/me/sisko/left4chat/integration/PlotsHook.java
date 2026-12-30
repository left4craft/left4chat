package me.sisko.left4chat.integration;

import java.util.Locale;

import com.plotsquared.core.configuration.Settings;
import com.plotsquared.core.player.MetaDataAccess;
import com.plotsquared.core.player.PlayerMetaDataKeys;
import com.plotsquared.core.player.PlotPlayer;
import com.plotsquared.core.plot.Plot;
import com.plotsquared.core.plot.PlotArea;

import org.bukkit.entity.Player;

/**
 * What we need from PlotSquared. Only Creative has it, so only touch this class
 * where it is running.
 */
public final class PlotsHook {

    /** From {@code plots.plot.16}. */
    private static final int PERK = 16;

    private PlotsHook() {
    }

    /**
     * Whether a {@code /plot claim} or {@code /plot auto} is about to fail
     * because the player has too many plots, although the perk would allow
     * another one. Counts the way PlotSquared does.
     *
     * @param player the player
     * @param args   what they typed after {@code /plot}
     * @return the perk's limit, or 0 if this isn't the case
     */
    public static int plotLimit(Player player, String[] args) {
        PlotPlayer<?> plotter = PlotPlayer.from(player);
        PlotArea area = switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ENGLISH)) {
            case "claim", "c" -> plotter.getCurrentPlot() instanceof Plot plot ? plot.getArea() : null;
            case "auto", "a" -> plotter.getApplicablePlotArea();
            default -> null;
        };
        if (area == null) {
            return 0;
        }

        int allowed = plotter.getAllowedPlots();
        int used = Settings.Limit.GLOBAL ? plotter.getPlotCount() : plotter.getPlotCount(area.getWorldName());
        if (used < allowed || allowed >= PERK) {
            return 0;
        }

        // Staff can give somebody extra plots.
        try (MetaDataAccess<Integer> granted =
                     plotter.accessPersistentMetaData(PlayerMetaDataKeys.PERSISTENT_GRANTED_PLOTS)) {
            return granted.get().orElse(0) > 0 ? 0 : PERK;
        }
    }
}
