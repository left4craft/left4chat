package me.sisko.left4chat.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;

import me.sisko.left4chat.sql.VoteRepository.Vote;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Needs an empty Postgres on this machine, with the password "test". */
@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES_PORT", matches = "\\d+")
class VoteRepositoryTest {

    private static final UUID ROSIE = UUID.randomUUID();
    private static final UUID ALEX = UUID.randomUUID();

    private final DiscordLinkRepository links = new DiscordLinkRepository(Logger.getAnonymousLogger(),
            new DiscordLinkRepository.Settings("127.0.0.1", Integer.parseInt(System.getenv("TEST_POSTGRES_PORT")),
                    "postgres", "postgres", "test", "disable", 8, "discord_users"));
    private final VoteRepository votes = new VoteRepository(links.dataSource());

    @BeforeEach
    void tables() throws SQLException {
        run("DROP TABLE IF EXISTS votes, streaks",
                "CREATE TABLE streaks (uuid uuid PRIMARY KEY)",
                """
                CREATE TABLE votes (
                  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, uuid uuid NOT NULL, site text NOT NULL,
                  day integer NOT NULL, voted_at timestamptz NOT NULL, told boolean NOT NULL, paid_at timestamptz,
                  UNIQUE (uuid, site, day))""");
    }

    @AfterEach
    void close() {
        links.close();
    }

    private void run(String... statements) throws SQLException {
        try (Connection connection = links.dataSource().getConnection();
             Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    private void vote(UUID uuid, int count, boolean told) throws SQLException {
        run("INSERT INTO votes (uuid, site, day, voted_at, told) SELECT '" + uuid + "', 'site' || n, "
                + (told ? 1 : 2) + ", now(), " + told + " FROM generate_series(1, " + count + ") n");
    }

    @Test
    void paysEachVoteOnceUntilItIsPutBack() throws SQLException {
        vote(ROSIE, 2, true);
        vote(ROSIE, 3, false);
        vote(ALEX, 1, true);

        List<Vote> claimed = votes.claim(List.of(ROSIE));
        assertEquals(5, claimed.size());
        assertEquals(3, claimed.stream().filter(vote -> !vote.told()).count());
        assertTrue(votes.claim(List.of(ROSIE)).isEmpty());

        votes.unclaim(claimed.subList(0, 2));
        assertEquals(Set.copyOf(claimed.subList(0, 2)), Set.copyOf(votes.claim(List.of(ROSIE))));
        assertEquals(1, votes.claim(List.of(ROSIE, ALEX)).size());
    }

    @Test
    void claimsAtTheSameMomentNeverShareAVote() throws Exception {
        try (var threads = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < 50; round++) {
                UUID player = UUID.randomUUID();
                vote(player, 20, true);

                CountDownLatch start = new CountDownLatch(1);
                List<Future<List<Vote>>> claims = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    claims.add(threads.submit(() -> {
                        start.await();
                        return votes.claim(List.of(player));
                    }));
                }
                start.countDown();

                List<Vote> all = new ArrayList<>();
                for (var claim : claims) {
                    all.addAll(claim.get());
                }
                assertEquals(20, all.size());
                assertEquals(20, new HashSet<>(all).size());
            }
        }
    }

    /** The worst moment: the first claim has changed the rows, but is not saved yet. */
    @Test
    void secondClaimWaitsForTheFirst() throws Exception {
        vote(ROSIE, 3, true);
        try (var threads = Executors.newSingleThreadExecutor();
             Connection first = links.dataSource().getConnection();
             Statement statement = first.createStatement()) {
            first.setAutoCommit(false);
            statement.execute("UPDATE votes SET paid_at = now() WHERE paid_at IS NULL");

            Future<List<Vote>> second = threads.submit(() -> votes.claim(List.of(ROSIE)));
            assertThrows(TimeoutException.class, () -> second.get(500, TimeUnit.MILLISECONDS));
            first.commit();
            assertTrue(second.get().isEmpty());
            first.setAutoCommit(true);
        }
    }

    /** Postgres still runs the update after we gave up on it. Takes 10 seconds. */
    @Test
    void claimThatTimedOutIsNotKept() throws Exception {
        vote(ROSIE, 3, true);
        try (Connection stall = links.dataSource().getConnection();
             Statement statement = stall.createStatement()) {
            stall.setAutoCommit(false);
            statement.execute("LOCK TABLE votes");
            assertThrows(SQLException.class, () -> votes.claim(List.of(ROSIE)));
            stall.rollback();
        }
        assertEquals(3, votes.claim(List.of(ROSIE)).size());
    }

    @Test
    void streaksAreOnOnceSomebodyHasOne() throws SQLException {
        assertFalse(votes.anyStreaks());
        run("INSERT INTO streaks VALUES ('" + ROSIE + "')");
        assertTrue(votes.anyStreaks());

        run("DROP TABLE streaks");
        assertEquals("42P01", assertThrows(SQLException.class, votes::anyStreaks).getSQLState());
    }
}
