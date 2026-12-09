package com.devflow.common.web;

import jakarta.validation.constraints.Size;

/** A name/value pair used for HTTP headers, query parameters and similar lists. */
public record KeyValue(
        @Size(max = 256) String key,
        @Size(max = 8192) String value,
        Boolean enabled) {

    public boolean isEnabled() {
        return enabled == null || enabled;
    }
}
