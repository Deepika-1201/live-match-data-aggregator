package com.livematch.aggregator.support;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * Builds Provider A webhook bodies for tests.
 *
 * <pre>{@code
 * PushEvent.delivery("d1")
 *         .snapshot(1, 1, "live", 1, 4, 0, "0.4")
 *         .ball("b1", 1, 1, 1, 0, 4, "four");
 * }</pre>
 */
public final class PushEvent {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<String, Object> body = new LinkedHashMap<>();

    private PushEvent(String deliveryId) {
        body.put("provider", "provider-a");
        body.put("deliveryId", deliveryId);
        body.put("occurredAt", "2026-10-22T14:00:00.000Z");
        body.put("providerMatchId", "a-match-1001");
    }

    public static PushEvent delivery(String deliveryId) {
        return new PushEvent(deliveryId);
    }

    public PushEvent occurredAt(String isoInstant) {
        body.put("occurredAt", isoInstant);
        return this;
    }

    public PushEvent providerMatchId(String providerMatchId) {
        body.put("providerMatchId", providerMatchId);
        return this;
    }

    public PushEvent snapshot(long sequence, int revision, String status, int innings, int runs, int wickets, String overs) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sequence", sequence);
        snapshot.put("revision", revision);
        snapshot.put("status", status);
        snapshot.put("innings", innings);
        snapshot.put("runs", runs);
        snapshot.put("wickets", wickets);
        snapshot.put("overs", overs);
        body.put("snapshot", snapshot);
        return this;
    }

    public PushEvent ball(String ballId, long sequence, int revision, int innings, int over, int ball, String text) {
        Map<String, Object> commentary = new LinkedHashMap<>();
        commentary.put("ballId", ballId);
        commentary.put("sequence", sequence);
        commentary.put("revision", revision);
        commentary.put("innings", innings);
        commentary.put("over", over);
        commentary.put("ball", ball);
        commentary.put("text", text);
        body.put("commentary", commentary);
        return this;
    }

    /** Sets or overrides any top-level field, for building deliberately broken events. */
    public PushEvent with(String field, Object value) {
        body.put(field, value);
        return this;
    }

    /** Removes a top-level field, for building deliberately broken events. */
    public PushEvent without(String field) {
        body.remove(field);
        return this;
    }

    /** Overrides one field inside the snapshot, for building deliberately broken events. */
    @SuppressWarnings("unchecked")
    public PushEvent withSnapshotField(String field, Object value) {
        ((Map<String, Object>) body.get("snapshot")).put(field, value);
        return this;
    }

    /** Overrides one field inside the commentary item, for building deliberately broken events. */
    @SuppressWarnings("unchecked")
    public PushEvent withCommentaryField(String field, Object value) {
        ((Map<String, Object>) body.get("commentary")).put(field, value);
        return this;
    }

    public String json() {
        return JSON.writeValueAsString(body);
    }
}
