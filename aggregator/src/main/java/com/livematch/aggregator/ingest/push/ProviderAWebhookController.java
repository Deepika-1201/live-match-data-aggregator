package com.livematch.aggregator.ingest.push;

import com.livematch.aggregator.ingest.IngestResult;
import com.livematch.aggregator.ingest.IngestionService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives Provider A's webhook events.
 *
 * <p>The response is written only after the transaction has committed, so:
 * <ul>
 *   <li>{@code 200} means the delivery is durably stored (or already was). Do not retry.</li>
 *   <li>{@code 400} and {@code 422} mean the event can never be accepted as it is. Do not retry
 *       unchanged.</li>
 *   <li>{@code 5xx}, a timeout or a dropped connection mean the outcome is unknown. Retry with
 *       the same {@code deliveryId}; a retry of an already stored delivery is skipped.</li>
 * </ul>
 */
@RestController
public class ProviderAWebhookController {

    private static final Logger log = LoggerFactory.getLogger(ProviderAWebhookController.class);

    private final IngestionService ingestion;

    public ProviderAWebhookController(IngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping("/webhooks/provider-a")
    public WebhookAck receive(@Valid @RequestBody ProviderAEvent event) {
        IngestResult result = ingestion.ingestPush(event.toMatchUpdate(), event.deliveryId());

        if (result.duplicateDelivery()) {
            log.info("push provider-a delivery={} match={} duplicate delivery, state unchanged",
                    event.deliveryId(), result.matchId());
        } else {
            log.info("push provider-a delivery={} match={} snapshot={} commentary={}",
                    event.deliveryId(), result.matchId(), describeSnapshot(event, result), describeCommentary(event, result));
        }
        return WebhookAck.of(event.deliveryId(), result);
    }

    private static String describeSnapshot(ProviderAEvent event, IngestResult result) {
        ProviderAEvent.Snapshot snapshot = event.snapshot();
        if (snapshot == null) {
            return "absent";
        }
        return "(%d,%d) %s".formatted(snapshot.sequence(), snapshot.revision(), result.snapshot());
    }

    private static String describeCommentary(ProviderAEvent event, IngestResult result) {
        ProviderAEvent.Commentary commentary = event.commentary();
        if (commentary == null) {
            return "absent";
        }
        return "%s rev %d %s".formatted(commentary.ballId(), commentary.revision(), result.commentary());
    }
}
