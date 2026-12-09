package com.devflow.auth.service;

import java.util.UUID;

/** Published after a user registers; other modules (e.g. workspaces) react without coupling to auth. */
public record UserRegisteredEvent(UUID userId, String displayName) {
}
