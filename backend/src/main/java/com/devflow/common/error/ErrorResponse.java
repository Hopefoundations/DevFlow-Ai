package com.devflow.common.error;

import java.time.Instant;
import java.util.Map;

/** Uniform JSON error body returned by every endpoint. */
public record ErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        Map<String, String> fieldErrors) {

    public static ErrorResponse of(int status, String code, String message, String path) {
        return new ErrorResponse(Instant.now(), status, code, message, path, null);
    }
}
