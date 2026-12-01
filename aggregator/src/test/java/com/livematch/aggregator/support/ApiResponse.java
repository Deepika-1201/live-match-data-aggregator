package com.livematch.aggregator.support;

import com.jayway.jsonpath.JsonPath;

/** An HTTP response with helpers to read values out of its JSON body. */
public record ApiResponse(int status, String contentType, String body) {

    /** Reads one value with a JsonPath expression such as {@code $.items[*].ballId}. */
    public <T> T read(String jsonPath) {
        return JsonPath.read(body, jsonPath);
    }
}
