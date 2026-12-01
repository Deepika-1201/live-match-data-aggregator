package com.livematch.aggregator.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.livematch.aggregator.domain.MatchStatus;
import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.domain.ScoreSnapshot;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores the latest applied scoreboard per provider and match. */
@Repository
public class ScoreSnapshotRepository {

    /**
     * The snapshot rule, as one atomic statement.
     *
     * <p>No row yet: insert. Row exists: overwrite it only when the incoming
     * {@code (sequence, revision)} is strictly greater than the stored one, comparing
     * {@code sequence} first. Otherwise the statement changes nothing.
     *
     * <p>Because the comparison and the write happen inside a single statement, two updates
     * racing for the same row cannot both read the old version and then overwrite each other.
     */
    private static final String APPLY_IF_NEWER = """
            INSERT INTO score_snapshots
                (match_id, provider, sequence, revision, status, innings, runs, wickets, overs,
                 provider_time, applied_at)
            VALUES
                (:matchId, :provider, :sequence, :revision, :status, :innings, :runs, :wickets, :overs,
                 :providerTime, :appliedAt)
            ON CONFLICT (match_id, provider) DO UPDATE SET
                sequence      = excluded.sequence,
                revision      = excluded.revision,
                status        = excluded.status,
                innings       = excluded.innings,
                runs          = excluded.runs,
                wickets       = excluded.wickets,
                overs         = excluded.overs,
                provider_time = excluded.provider_time,
                applied_at    = excluded.applied_at
            WHERE (excluded.sequence, excluded.revision) > (score_snapshots.sequence, score_snapshots.revision)
            """;

    private static final String SELECT_COLUMNS = """
            SELECT match_id, provider, sequence, revision, status, innings, runs, wickets, overs,
                   provider_time, applied_at
              FROM score_snapshots
            """;

    private final JdbcClient jdbc;

    public ScoreSnapshotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Applies the snapshot when it is strictly newer than the one stored for the same provider
     * and match.
     *
     * @return {@code true} when the snapshot was stored, {@code false} when it was not newer and
     *         the stored row was left untouched
     */
    public boolean applyIfNewer(String matchId, Provider provider, ScoreSnapshot snapshot, Instant appliedAt) {
        int rowsChanged = jdbc.sql(APPLY_IF_NEWER)
                .param("matchId", matchId)
                .param("provider", provider.id())
                .param("sequence", snapshot.sequence())
                .param("revision", snapshot.revision())
                .param("status", snapshot.status().wireValue())
                .param("innings", snapshot.innings())
                .param("runs", snapshot.runs())
                .param("wickets", snapshot.wickets())
                .param("overs", snapshot.overs())
                .param("providerTime", SqlTime.toText(snapshot.providerTime()), Types.VARCHAR)
                .param("appliedAt", SqlTime.toText(appliedAt))
                .update();
        return rowsChanged == 1;
    }

    public Optional<StoredSnapshot> find(String matchId, Provider provider) {
        return jdbc.sql(SELECT_COLUMNS + " WHERE match_id = :matchId AND provider = :provider")
                .param("matchId", matchId)
                .param("provider", provider.id())
                .query(ScoreSnapshotRepository::mapRow)
                .optional();
    }

    /** Every stored snapshot, for the match list. At most one row per provider per match. */
    public List<StoredSnapshot> findAll() {
        return jdbc.sql(SELECT_COLUMNS)
                .query(ScoreSnapshotRepository::mapRow)
                .list();
    }

    private static StoredSnapshot mapRow(ResultSet row, int rowNumber) throws SQLException {
        ScoreSnapshot snapshot = new ScoreSnapshot(
                row.getLong("sequence"),
                row.getInt("revision"),
                MatchStatus.fromWireValue(row.getString("status")),
                row.getInt("innings"),
                row.getInt("runs"),
                row.getInt("wickets"),
                row.getString("overs"),
                SqlTime.fromText(row.getString("provider_time")));
        return new StoredSnapshot(
                row.getString("match_id"),
                Provider.fromId(row.getString("provider")),
                snapshot,
                Instant.parse(row.getString("applied_at")));
    }
}
