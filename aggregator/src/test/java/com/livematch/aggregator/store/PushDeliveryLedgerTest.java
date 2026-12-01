package com.livematch.aggregator.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import com.livematch.aggregator.domain.Provider;
import com.livematch.aggregator.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PushDeliveryLedgerTest extends IntegrationTestBase {

    private static final Instant NOW = Instant.parse("2026-10-22T14:00:00Z");

    @Autowired
    private PushDeliveryLedger ledger;

    @Test
    void theFirstSightingIsRecordedAndARepeatIsNot() {
        assertThat(rowCount("push_deliveries")).isZero();

        assertThat(ledger.recordIfFirst(Provider.PROVIDER_A, "d-1", "match-1001", NOW)).isTrue();
        assertThat(ledger.recordIfFirst(Provider.PROVIDER_A, "d-1", "match-1001", NOW.plusSeconds(5))).isFalse();

        // One row, and it still carries the time of the first sighting.
        assertThat(rowCount("push_deliveries")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT received_at FROM push_deliveries").query(String.class).single())
                .isEqualTo(NOW.toString());
    }

    @Test
    void theKeyIsProviderPlusDeliveryId() {
        assertThat(ledger.recordIfFirst(Provider.PROVIDER_A, "d-1", "match-1001", NOW)).isTrue();

        // Same delivery id from another provider is a different delivery.
        assertThat(ledger.recordIfFirst(Provider.PROVIDER_B, "d-1", "match-1001", NOW)).isTrue();
        assertThat(ledger.recordIfFirst(Provider.PROVIDER_A, "d-2", "match-1001", NOW)).isTrue();
    }
}
