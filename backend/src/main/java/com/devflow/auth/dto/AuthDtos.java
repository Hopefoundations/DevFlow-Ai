package com.devflow.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Request/response DTOs for authentication and the user profile. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public static final String PASSWORD_RULE = "^(?=.*[A-Za-z])(?=.*\\d).{8,128}$";
    public static final String PASSWORD_MESSAGE = "Password must be 8-128 characters and contain at least one letter and one number";

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Pattern(regexp = PASSWORD_RULE, message = PASSWORD_MESSAGE) String password,
            @NotBlank @Size(max = 100) String displayName) {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 128) String password) {
    }

    public record UserDto(UUID id, String email, String displayName, List<String> roles, Instant createdAt) {
    }

    public record AuthResponse(String accessToken, String tokenType, long expiresIn, UserDto user) {
    }

    public record UpdateProfileRequest(@NotBlank @Size(max = 100) String displayName) {
    }

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 128) String currentPassword,
            @NotBlank @Pattern(regexp = PASSWORD_RULE, message = PASSWORD_MESSAGE) String newPassword) {
    }

    /** Minimal public view of another user (e.g. task assignee). */
    public record UserSummary(UUID id, String email, String displayName) {
    }
}
