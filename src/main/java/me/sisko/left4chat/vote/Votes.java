package me.sisko.left4chat.vote;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import java.util.stream.Collectors;

import me.sisko.left4chat.integration.EssentialsHook;
import me.sisko.left4chat.sql.VoteRepository;
import me.sisko.left4chat.sql.VoteRepository.Vote;
import me.sisko.left4chat.text.AmpersandColors;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;

/**
 * Knows whether voting streaks are on, and gives $100 for every vote on the
 * server that pays.
 *
 * <p>A vote is marked as paid before the money is given, so that it can't be
 * paid twice. If the money can't be given after all, the mark is taken off.
 */
public final class Votes implements AutoCloseable {

    private static final int REWARD = 100;

    /** What a missing table is called in Postgres. */
    private static final String UNDEFINED_TABLE = "42P01";

    private final Plugin plugin;
    private final VoteRepository votes;
    private final boolean pays;
    private final BukkitTask task;

    /** Marked as paid, but the money wasn't given yet. */
    private final Queue<Vote> claimed = new ConcurrentLinkedQueue<>();

    /** Marked as paid, but the money couldn't be given. */
    private final Queue<Vote> unpaid = new ConcurrentLinkedQueue<>();

    private volatile boolean streaksOn;
    private boolean failing;
    private boolean closed;

    /**
     * Starts checking every minute.
     *
     * @param plugin the plugin
     * @param votes  the votes
     * @param pays   whether this server gives the money. Needs EssentialsX
     */
    public Votes(Plugin plugin, VoteRepository votes, boolean pays) {
        this.plugin = plugin;
        this.votes = votes;
        this.pays = pays;
        this.task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> check(
                plugin.getServer().getOnlinePlayers().stream().map(Player::getUniqueId).toList()), 20L, 1200L);
    }

    /**
     * Whether the proxy counts streaks. Never blocks. Players shouldn't hear
     * about streaks before that.
     *
     * @return whether streaks are on
     */
    public boolean streaksOn() {
        return streaksOn;
    }

    /**
     * Pays a player for their votes, if they are here.
     *
     * @param uuid the player
     */
    public void pay(UUID uuid) {
        if (pays && plugin.getServer().getPlayer(uuid) != null) {
            check(List.of(uuid));
        }
    }

    private void check(Collection<UUID> players) {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> claim(players));
    }

    /** Synchronized with {@link #close}, so that nothing is claimed after it. */
    private synchronized void claim(Collection<UUID> players) {
        if (closed) {
            return;
        }
        try {
            if (!streaksOn) {
                streaksOn = votes.anyStreaks();
            }
            putBack();
            if (pays && streaksOn && !players.isEmpty()) {
                claimed.addAll(votes.claim(players));
            }
            failing = false;
        } catch (SQLException e) {
            if (!failing) {
                plugin.getLogger().warning(UNDEFINED_TABLE.equals(e.getSQLState())
                        ? "There are no vote tables yet, so voting streaks are off here."
                        : "Can't read the votes. Trying again every minute: " + e.getMessage());
            }
            failing = true;
        }
        if (!claimed.isEmpty()) {
            try {
                plugin.getServer().getScheduler().runTask(plugin, this::give);
            } catch (IllegalPluginAccessException e) {
                // The server is stopping, and close() puts them back.
            }
        }
    }

    private void putBack() throws SQLException {
        List<Vote> batch = List.copyOf(unpaid);
        if (!batch.isEmpty()) {
            votes.unclaim(batch);
            unpaid.removeAll(batch);
        }
    }

    private void give() {
        List<Vote> batch = new ArrayList<>();
        for (Vote vote; (vote = claimed.poll()) != null;) {
            batch.add(vote);
        }
        Map<UUID, List<Vote>> byPlayer = batch.stream().collect(Collectors.groupingBy(Vote::uuid));
        byPlayer.forEach(this::give);
    }

    private void give(UUID uuid, List<Vote> votes) {
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) {
            unpaid.addAll(votes);
            return;
        }
        try {
            EssentialsHook.giveMoney(player, REWARD * votes.size());
        } catch (Exception | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not pay " + player.getName() + " for "
                    + votes.size() + " votes. Trying again in a minute", e);
            unpaid.addAll(votes);
            return;
        }

        long untold = votes.stream().filter(vote -> !vote.told()).count();
        if (untold > 0) {
            player.sendMessage(AmpersandColors.format(String.format(Locale.US,
                    "&6+$%,d from votes while you were offline.", REWARD * untold)));
        }
    }

    /** Waits for a query that is running. Votes not paid yet are paid after the restart. */
    @Override
    public synchronized void close() {
        closed = true;
        task.cancel();
        for (Vote vote; (vote = claimed.poll()) != null;) {
            unpaid.add(vote);
        }
        try {
            putBack();
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "These votes are marked as paid but weren't: " + unpaid, e);
        }
    }
}
