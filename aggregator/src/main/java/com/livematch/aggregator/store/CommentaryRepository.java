package com.livematch.aggregator.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

import com.livematch.aggregator.domain.CommentaryItem;
import com.livematch.aggregator.domain.Provider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores one row per logical ball per provider, holding the newest applied revision. */
@Repository
public class CommentaryRepository {

    /**
     * The commentary rule, as one atomic statement.
     *
     * <p>Unknown ball: insert. Known ball: replace the stored item only when the incoming
     * {@code revision} is greater. An equal or lower revision changes nothing. The primary key
     * {@code (match_id, provider, ball_id)} guarantees there is never a second copy of a ball.
     */
    private static final String APPLY_IF_NEWER_REVISION = """
            INSERT INTO commentary_items
                (match_id, provider, ball_id, sequence, revision, innings, over_number, ball_number, text,
                 provider_time, applied_at)
            VALUES
                (:matchId, :provider, :ballId, :sequence, :revision, :innings, :over, :ball, :text,
                 :providerTime, :appliedAt)
            ON CONFLICT (match_id, provider, ball_id) DO UPDATE SET
                sequence      = excluded.sequence,
                revision      = excluded.revision,
                innings       = excluded.innings,
                over_number   = excluded.over_number,
                ball_number   = excluded.ball_number,
                text          = excluded.text,
                provider_time = excluded.provider_time,
                applied_at    = excluded.applied_at
            WHERE excluded.revision > commentary_items.revision
            """;

    /** Display order is the provider's commentary sequence, never arrival time. */
    private static final String FIND_IN_DISPLAY_ORDER = """
            SELECT ball_id, sequence, revision, innings, over_number, ball_number, text,
                   provider_time, applied_at
              FROM commentary_items
             WHERE match_id = :matchId AND provider = :provider
             ORDER BY sequence, ball_id
            """;

    private final JdbcClient jdbc;

    public CommentaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Stores the item when the ball is new or the item carries a higher revision than the
     * stored one.
     *
     * @return {@code true} when the item was stored, {@code false} when its revision was not
     *         higher and the stored row was left untouched
     */
    public boolean applyIfNewerRevision(String matchId, Provider provider, CommentaryItem item, Instant appliedAt) {
        int rowsChanged = jdbc.sql(APPLY_IF_NEWER_REVISION)
                .param("matchId", matchId)
                .param("provider", provider.id())
                .param("ballId", item.ballId())
                .param("sequence", item.sequence())
                .param("revision", item.revision())
                .param("innings", item.innings())
                .param("over", item.over())
                .param("ball", item.ball())
                .param("text", item.text())
                .param("providerTime", SqlTime.toText(item.providerTime()), Types.VARCHAR)
                .param("appliedAt", SqlTime.toText(appliedAt))
                .update();
        return rowsChanged == 1;
    }

    /** All balls of one provider for one match, ordered by commentary sequence. */
    public List<StoredCommentaryItem> findInDisplayOrder(String matchId, Provider provider) {
        return jdbc.sql(FIND_IN_DISPLAY_ORDER)
                .param("matchId", matchId)
                .param("provider", provider.id())
                .query(CommentaryRepository::mapRow)
                .list();
    }

    public int count(String matchId, Provider provider) {
        return jdbc.sql("SELECT COUNT(*) FROM commentary_items WHERE match_id = :matchId AND provider = :provider")
                .param("matchId", matchId)
                .param("provider", provider.id())
                .query(Integer.class)
                .single();
    }

    private static StoredCommentaryItem mapRow(ResultSet row, int rowNumber) throws SQLException {
        CommentaryItem item = new CommentaryItem(
                row.getString("ball_id"),
                row.getLong("sequence"),
                row.getInt("revision"),
                row.getInt("innings"),
                row.getInt("over_number"),
                row.getInt("ball_number"),
                row.getString("text"),
                SqlTime.fromText(row.getString("provider_time")));
        return new StoredCommentaryItem(item, Instant.parse(row.getString("applied_at")));
    }
}
