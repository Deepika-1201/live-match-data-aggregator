package com.livematch.aggregator.ingest.poll;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

import com.livematch.aggregator.config.AggregatorProperties;
import com.livematch.aggregator.ingest.poll.ProviderBPayloads.CommentaryResponse;
import com.livematch.aggregator.ingest.poll.ProviderBPayloads.Response;
import com.livematch.aggregator.ingest.poll.ProviderBPayloads.ScoreResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * HTTP client for Provider B's two endpoints. It returns a response only when the status is
 * {@code 200} and the body is complete and valid; every other outcome is a
 * {@link ProviderFetchException}.
 */
@Component
public class ProviderBClient {

    private final HttpClient http;
    private final String baseUrl;
    private final Duration requestTimeout;
    private final JsonMapper json;
    private final Validator validator;

    public ProviderBClient(AggregatorProperties properties, JsonMapper json, Validator validator) {
        AggregatorProperties.ProviderB config = properties.providerB();
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(config.connectTimeout())
                .build();
        this.baseUrl = stripTrailingSlash(config.baseUrl().toString());
        this.requestTimeout = config.requestTimeout();
        this.json = json;
        this.validator = validator;
    }

    public ScoreResponse fetchScore(String providerMatchId) {
        return fetch(providerMatchId, "score", ScoreResponse.class);
    }

    public CommentaryResponse fetchCommentary(String providerMatchId) {
        return fetch(providerMatchId, "commentary", CommentaryResponse.class);
    }

    private <T extends Response> T fetch(String providerMatchId, String resource, Class<T> responseType) {
        URI uri = URI.create("%s/provider/matches/%s/%s".formatted(baseUrl, encodePathSegment(providerMatchId), resource));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .GET()
                .build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new ProviderFetchException("no response within " + requestTimeout.toMillis() + " ms", e);
        } catch (IOException e) {
            throw new ProviderFetchException("provider unreachable (" + e.getClass().getSimpleName() + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderFetchException("interrupted while waiting for the provider", e);
        }

        if (response.statusCode() != 200) {
            throw new ProviderFetchException("HTTP " + response.statusCode());
        }

        T body;
        try {
            body = json.readValue(response.body(), responseType);
        } catch (JacksonException e) {
            throw new ProviderFetchException("response body is not readable JSON for this endpoint", e);
        }
        if (body == null) {
            throw new ProviderFetchException("response body is empty");
        }

        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            ConstraintViolation<T> first = violations.iterator().next();
            throw new ProviderFetchException(
                    "invalid response: %s %s".formatted(first.getPropertyPath(), first.getMessage()));
        }
        // Never store an answer about one match under another match.
        if (!providerMatchId.equals(body.providerMatchId())) {
            throw new ProviderFetchException("response is for match '%s', asked for '%s'"
                    .formatted(body.providerMatchId(), providerMatchId));
        }
        return body;
    }

    private static String encodePathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
