package com.livematch.aggregator.support;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.json.JsonMapper;

/**
 * A scriptable stand-in for Provider B: a real HTTP server on a free local port whose two
 * responses a test sets explicitly. Nothing changes unless the test changes it, so every poll
 * in a test is deterministic.
 */
public final class StubProviderB {

    public static final String PROVIDER_MATCH_ID = "b-match-1001";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final AtomicInteger scoreRequests = new AtomicInteger();
    private final AtomicInteger commentaryRequests = new AtomicInteger();

    private volatile Reply scoreReply;
    private volatile Reply commentaryReply;
    private volatile Duration delay = Duration.ZERO;

    private StubProviderB(HttpServer server) {
        this.server = server;
        reset();
    }

    public static StubProviderB start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            StubProviderB stub = new StubProviderB(server);
            String matchPath = "/provider/matches/" + PROVIDER_MATCH_ID;
            server.createContext(matchPath + "/score", exchange -> stub.respond(exchange, stub.scoreRequests, stub.scoreReply));
            server.createContext(matchPath + "/commentary",
                    exchange -> stub.respond(exchange, stub.commentaryRequests, stub.commentaryReply));
            server.setExecutor(Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "stub-provider-b");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    /** Back to the starting point: both endpoints unavailable, no delay, counters at zero. */
    public void reset() {
        scoreReply = new Reply(503, "{\"error\":\"not scripted\"}");
        commentaryReply = new Reply(503, "{\"error\":\"not scripted\"}");
        delay = Duration.ZERO;
        scoreRequests.set(0);
        commentaryRequests.set(0);
    }

    // ---- score endpoint ----

    public void score(long sequence, int revision, String status, int innings, int runs, int wickets, String overs) {
        score(sequence, revision, status, innings, runs, wickets, overs, "2026-10-22T14:00:00.000Z");
    }

    public void score(long sequence, int revision, String status, int innings, int runs, int wickets, String overs,
                      String asOf) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sequence", sequence);
        snapshot.put("revision", revision);
        snapshot.put("status", status);
        snapshot.put("innings", innings);
        snapshot.put("runs", runs);
        snapshot.put("wickets", wickets);
        snapshot.put("overs", overs);
        snapshot.put("asOf", asOf);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", "provider-b");
        body.put("providerMatchId", PROVIDER_MATCH_ID);
        body.put("snapshot", snapshot);
        scoreReply = new Reply(200, JSON.writeValueAsString(body));
    }

    public void scoreRespondsWith(int status, String body) {
        scoreReply = new Reply(status, body);
    }

    // ---- commentary endpoint ----

    @SafeVarargs
    public final void commentary(Map<String, Object>... items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", "provider-b");
        body.put("providerMatchId", PROVIDER_MATCH_ID);
        body.put("items", List.of(items));
        commentaryReply = new Reply(200, JSON.writeValueAsString(body));
    }

    public void commentaryRespondsWith(int status, String body) {
        commentaryReply = new Reply(status, body);
    }

    /** One item of the commentary list. */
    public static Map<String, Object> ball(String ballId, long sequence, int revision, int innings, int over, int ball,
                                           String text) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("ballId", ballId);
        item.put("sequence", sequence);
        item.put("revision", revision);
        item.put("innings", innings);
        item.put("over", over);
        item.put("ball", ball);
        item.put("text", text);
        item.put("occurredAt", "2026-10-22T14:00:00.000Z");
        return item;
    }

    // ---- faults ----

    /** Both endpoints answer with this status, as during a provider outage. */
    public void failWith(int status) {
        scoreReply = new Reply(status, "{\"error\":\"temporarily unavailable\"}");
        commentaryReply = new Reply(status, "{\"error\":\"temporarily unavailable\"}");
    }

    /** Both endpoints wait this long before answering. */
    public void respondAfter(Duration delay) {
        this.delay = delay;
    }

    public int scoreRequests() {
        return scoreRequests.get();
    }

    public int commentaryRequests() {
        return commentaryRequests.get();
    }

    private void respond(HttpExchange exchange, AtomicInteger counter, Reply reply) throws IOException {
        counter.incrementAndGet();
        try (exchange) {
            if (!delay.isZero()) {
                Thread.sleep(delay.toMillis());
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (bytes.length == 0) {
                exchange.sendResponseHeaders(reply.status(), -1);
            } else {
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record Reply(int status, String body) {
    }
}
