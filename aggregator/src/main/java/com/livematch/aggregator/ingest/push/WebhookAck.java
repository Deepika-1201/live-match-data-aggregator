package com.livematch.aggregator.ingest.push;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.livematch.aggregator.ingest.IngestResult;
import org.jspecify.annotations.Nullable;

/**
 * Body of a {@code 200 OK} webhook response. Receiving it means the delivery is durably stored
 * and must not be retried.
 *
 * @param result     {@code processed} the first time a delivery is seen, {@code duplicate} for a
 *                   delivery that had already been processed and was skipped
 * @param snapshot   {@code applied}, {@code ignored} (not strictly newer than the stored
 *                   snapshot) or {@code absent}; omitted for a duplicate
 * @param commentary {@code applied}, {@code ignored} (revision not higher than the stored one)
 *                   or {@code absent}; omitted for a duplicate
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebhookAck(
        String deliveryId,
        String result,
        String matchId,
        @Nullable String snapshot,
        @Nullable String commentary) {

    static WebhookAck of(String deliveryId, IngestResult result) {
        if (result.duplicateDelivery()) {
            return new WebhookAck(deliveryId, "duplicate", result.matchId(), null, null);
        }
        return new WebhookAck(
                deliveryId,
                "processed",
                result.matchId(),
                result.snapshot().name().toLowerCase(Locale.ROOT),
                result.commentary().name().toLowerCase(Locale.ROOT));
    }
}
