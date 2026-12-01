package com.livematch.mock.providera.support;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A real local HTTP server standing in for the aggregator's webhook. It records every request
 * it receives and answers with the statuses a test scripts, or 200 when nothing is scripted.
 */
public final class RecordingWebhook implements AutoCloseable {

    /** One received request. */
    public record Received(String method, String contentType, String body) {

        public String deliveryId() {
            return JsonPath.read(body, "$.deliveryId");
        }
    }

    private final HttpServer server;
    private final List<Received> received = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Integer> scriptedStatuses = new ArrayDeque<>();

    private RecordingWebhook(HttpServer server) {
        this.server = server;
    }

    public static RecordingWebhook start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            RecordingWebhook webhook = new RecordingWebhook(server);
            server.createContext("/webhooks/provider-a", webhook::handle);
            server.start();
            return webhook;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public URI url() {
        return URI.create("http://localhost:" + server.getAddress().getPort() + "/webhooks/provider-a");
    }

    /** The next requests are answered with these statuses, in order. After that, 200 again. */
    public synchronized void answerNextWith(Integer... statuses) {
        scriptedStatuses.addAll(List.of(statuses));
    }

    public List<Received> received() {
        return List.copyOf(received);
    }

    public List<String> receivedDeliveryIds() {
        return received().stream().map(Received::deliveryId).toList();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(
                    exchange.getRequestMethod(),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    body));

            int status = nextStatus();
            String answer = status == 200
                    ? "{\"deliveryId\":\"" + JsonPath.<String>read(body, "$.deliveryId")
                            + "\",\"result\":\"processed\",\"snapshot\":\"applied\",\"commentary\":\"applied\"}"
                    : "{\"title\":\"scripted failure\",\"status\":" + status + "}";
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    private synchronized int nextStatus() {
        Integer scripted = scriptedStatuses.poll();
        return scripted == null ? 200 : scripted;
    }
}
