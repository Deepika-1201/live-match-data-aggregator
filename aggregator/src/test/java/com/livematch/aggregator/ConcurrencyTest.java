package com.livematch.aggregator;

import static com.livematch.aggregator.support.PushEvent.delivery;
import static com.livematch.aggregator.support.StubProviderB.ball;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.livematch.aggregator.support.ApiResponse;
import com.livematch.aggregator.support.IntegrationTestBase;
import com.livematch.aggregator.support.PushEvent;
import org.junit.jupiter.api.Test;

/**
 * Updates for the same match processed at the same time. Whatever order the threads happen to
 * run in, the stored result must be the one the snapshot, revision and duplicate rules define.
 */
class ConcurrencyTest extends IntegrationTestBase {

    private static final int BALLS = 40;
    private static final int SENDER_THREADS = 16;

    @Test
    void concurrentDeliveriesStillObeyTheSnapshotRevisionAndDuplicateRules() throws Exception {
        List<PushEvent> deliveries = new ArrayList<>();
        // 40 deliveries, each with a snapshot (n, 1) and a ball, each sent three times.
        for (int n = 1; n <= BALLS; n++) {
            PushEvent event = delivery("d" + n)
                    .snapshot(n, 1, "live", 1, n * 2, 0, "0." + n)
                    .ball("b" + n, n, 1, 1, 0, n, "ball " + n);
            deliveries.addAll(List.of(event, event, event));
        }
        // Two corrections of ball 7 and one score correction of the newest snapshot, each sent twice.
        PushEvent secondWording = delivery("b7-rev2").ball("b7", 7, 2, 1, 0, 7, "ball 7, second wording");
        PushEvent finalWording = delivery("b7-rev3").ball("b7", 7, 3, 1, 0, 7, "ball 7, final wording");
        PushEvent scoreCorrection = delivery("score-fix").snapshot(BALLS, 2, "live", 1, 999, 9, "corrected");
        deliveries.addAll(List.of(secondWording, secondWording, finalWording, finalWording, scoreCorrection, scoreCorrection));
        // A fixed seed: the submission order is the same on every run. Only thread timing varies.
        Collections.shuffle(deliveries, new Random(42));

        providerB.score(15, 1, "live", 1, 70, 1, "6.0");
        providerB.commentary(
                ball("inn1-0.1", 10, 1, 1, 0, 1, "B: first"),
                ball("inn1-0.2", 20, 1, 1, 0, 2, "B: second"));

        ExecutorService senders = Executors.newFixedThreadPool(SENDER_THREADS);
        ExecutorService pollerThread = Executors.newSingleThreadExecutor();
        CountDownLatch startTogether = new CountDownLatch(1);
        try {
            List<Future<ApiResponse>> responses = new ArrayList<>();
            for (PushEvent event : deliveries) {
                responses.add(senders.submit(() -> {
                    startTogether.await();
                    return push(event);
                }));
            }
            // Provider B is polled over and over while the webhook is under load.
            Future<?> polling = pollerThread.submit(() -> {
                startTogether.await();
                for (int cycle = 0; cycle < 25; cycle++) {
                    poller.pollAll();
                }
                return null;
            });

            startTogether.countDown();

            Map<String, Integer> processedCountByDelivery = new HashMap<>();
            for (Future<ApiResponse> future : responses) {
                ApiResponse response = future.get(60, TimeUnit.SECONDS);
                assertThat(response.status()).isEqualTo(200);
                if ("processed".equals(response.<String>read("$.result"))) {
                    processedCountByDelivery.merge(response.read("$.deliveryId"), 1, Integer::sum);
                }
            }
            polling.get(60, TimeUnit.SECONDS);

            // Duplicate rule: every deliveryId was processed exactly once, however many copies raced.
            assertThat(processedCountByDelivery).hasSize(BALLS + 3);
            assertThat(processedCountByDelivery.values()).containsOnly(1);
            assertThat(rowCount("push_deliveries")).isEqualTo(BALLS + 3);
        } finally {
            senders.shutdownNow();
            pollerThread.shutdownNow();
        }

        // Snapshot rule: the greatest (sequence, revision) won, which is the correction (40, 2).
        ApiResponse score = getScore();
        assertThat(score.<Integer>read("$.sequence")).isEqualTo(BALLS);
        assertThat(score.<Integer>read("$.revision")).isEqualTo(2);
        assertThat(clientScore()).isEqualTo("999/9 in corrected");

        // Revision rule: one entry per ball, in sequence order, ball 7 at its highest revision.
        List<String> expectedBallIds = IntStream.rangeClosed(1, BALLS).mapToObj(n -> "b" + n).toList();
        assertThat(clientBallIds()).containsExactlyElementsOf(expectedBallIds);
        assertThat(getCommentary().<Integer>read("$.items[6].revision")).isEqualTo(3);
        assertThat(getCommentary().<String>read("$.items[6].text")).isEqualTo("ball 7, final wording");

        // Provider B's rows were written concurrently and are intact and separate.
        ApiResponse providers = getProviders();
        assertThat(providers.<Integer>read("$.providers[1].snapshot.sequence")).isEqualTo(15);
        assertThat(providers.<Integer>read("$.providers[1].commentaryCount")).isEqualTo(2);
        assertThat(providers.<Integer>read("$.providers[1].poll.score.consecutiveFailures")).isZero();
        assertThat(rowCount("commentary_items")).isEqualTo(BALLS + 2);
        assertThat(rowCount("score_snapshots")).isEqualTo(2);
    }
}
