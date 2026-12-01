package com.livematch.aggregator.store;

import java.time.Instant;

import com.livematch.aggregator.domain.Provider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Remembers every processed webhook delivery, keyed by {@code (provider, deliveryId)}.
 *
 * <p>This is what makes a retried delivery a no-op. The ledger row is written in the same
 * transaction as the state the delivery changes, so the two can never disagree: either the
 * delivery is recorded and its effects are stored, or neither happened.
 */
@Repository
public class PushDeliveryLedger {

    private static final String RECORD_IF_FIRST = """
            INSERT INTO push_deliveries (provider, delivery_id, match_id, received_at)
            VALUES (:provider, :deliveryId, :matchId, :receivedAt)
            ON CONFLICT (provider, delivery_id) DO NOTHING
            """;

    private final JdbcClient jdbc;

    public PushDeliveryLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records the delivery unless it was recorded before.
     *
     * @return {@code true} for the first time this delivery is seen, {@code false} for a repeat
     */
    public boolean recordIfFirst(Provider provider, String deliveryId, String matchId, Instant receivedAt) {
        int rowsInserted = jdbc.sql(RECORD_IF_FIRST)
                .param("provider", provider.id())
                .param("deliveryId", deliveryId)
                .param("matchId", matchId)
                .param("receivedAt", SqlTime.toText(receivedAt))
                .update();
        return rowsInserted == 1;
    }

    public boolean contains(Provider provider, String deliveryId) {
        return jdbc.sql("SELECT COUNT(*) FROM push_deliveries WHERE provider = :provider AND delivery_id = :deliveryId")
                .param("provider", provider.id())
                .param("deliveryId", deliveryId)
                .query(Integer.class)
                .single() > 0;
    }
}
