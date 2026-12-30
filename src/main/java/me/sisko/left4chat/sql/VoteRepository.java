package me.sisko.left4chat.sql;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

/**
 * The votes that the proxy saves. We only mark them as paid. Everything here
 * blocks; call from an async thread.
 *
 * <p>The website creates the tables, so they can be missing.
 */
public final class VoteRepository {

    private final DataSource dataSource;

    public VoteRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * One vote.
     *
     * @param id   its row
     * @param uuid who voted
     * @param told whether the proxy told them about the money
     */
    public record Vote(long id, UUID uuid, boolean told) {
    }

    /**
     * Whether anybody ever had a streak, which means that the proxy counts them.
     *
     * @return whether streaks are on
     * @throws SQLException if the query failed
     */
    public boolean anyStreaks() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT EXISTS (SELECT FROM streaks)");
             ResultSet set = statement.executeQuery()) {
            set.next();
            return set.getBoolean(1);
        }
    }

    /**
     * Marks these players' unpaid votes as paid. Of two calls at once, the
     * second waits for the first and then no longer sees its votes as unpaid.
     *
     * <p>In a transaction, so that Postgres drops the marks if we time out before
     * we know which votes they were. The pool turns autocommit back on.
     *
     * @param players who to pay
     * @return the votes to give money for
     * @throws SQLException if the query failed
     */
    public List<Vote> claim(Collection<UUID> players) throws SQLException {
        List<Vote> votes = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     UPDATE votes SET paid_at = now()
                     WHERE uuid = ANY (?) AND paid_at IS NULL
                     RETURNING id, uuid, told""")) {
            connection.setAutoCommit(false);
            statement.setArray(1, connection.createArrayOf("uuid", players.toArray()));
            try (ResultSet set = statement.executeQuery()) {
                while (set.next()) {
                    votes.add(new Vote(set.getLong("id"), set.getObject("uuid", UUID.class), set.getBoolean("told")));
                }
            }
            connection.commit();
        }
        return votes;
    }

    /**
     * Marks claimed votes as unpaid again.
     *
     * @param votes votes that nobody got money for
     * @throws SQLException if the query failed
     */
    public void unclaim(Collection<Vote> votes) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE votes SET paid_at = NULL WHERE id = ANY (?)")) {
            statement.setArray(1, connection.createArrayOf("bigint", votes.stream().map(Vote::id).toArray()));
            statement.executeUpdate();
        }
    }
}
