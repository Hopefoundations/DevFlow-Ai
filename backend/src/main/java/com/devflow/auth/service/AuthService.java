package com.devflow.auth.service;

import com.devflow.auth.domain.RefreshToken;
import com.devflow.auth.domain.Role;
import com.devflow.auth.domain.User;
import com.devflow.auth.dto.AuthDtos.AuthResponse;
import com.devflow.auth.dto.AuthDtos.LoginRequest;
import com.devflow.auth.dto.AuthDtos.RegisterRequest;
import com.devflow.auth.repository.RefreshTokenRepository;
import com.devflow.auth.repository.RoleRepository;
import com.devflow.auth.repository.UserRepository;
import com.devflow.common.crypto.Tokens;
import com.devflow.common.error.ApiException;
import com.devflow.config.DevFlowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** Result of a successful authentication: the JSON body plus the raw refresh token for the cookie. */
    public record AuthResult(AuthResponse response, String refreshToken) {
    }

    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final DevFlowProperties properties;
    private final ApplicationEventPublisher events;
    private final String dummyHash;

    public AuthService(UserRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, JwtService jwtService, DevFlowProperties properties,
                       ApplicationEventPublisher events) {
        this.users = users;
        this.roles = roles;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.properties = properties;
        this.events = events;
        // Used to keep login timing similar whether or not the email exists (prevents user enumeration).
        this.dummyHash = passwordEncoder.encode(Tokens.randomUrlSafe(16));
    }

    @Transactional
    public AuthResult register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("An account with this email already exists");
        }
        User user = new User();
        user.setEmail(email);
        user.setDisplayName(request.displayName().trim());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.getRoles().add(roles.findByName(Role.USER).orElseThrow());
        String adminEmail = properties.security().bootstrapAdminEmail();
        if (adminEmail != null && !adminEmail.isBlank() && normalizeEmail(adminEmail).equals(email)) {
            user.getRoles().add(roles.findByName(Role.ADMIN).orElseThrow());
            log.info("Bootstrap admin role granted to new user {}", user.getId());
        }
        users.saveAndFlush(user);
        events.publishEvent(new UserRegisteredEvent(user.getId(), user.getDisplayName()));
        log.info("User registered: {}", user.getId());
        return issueTokens(user, UUID.randomUUID());
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        Optional<User> found = users.findByEmail(normalizeEmail(request.email()));
        if (found.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw ApiException.unauthorized("Invalid email or password");
        }
        User user = found.get();
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash()) || !user.isEnabled()) {
            throw ApiException.unauthorized("Invalid email or password");
        }
        return issueTokens(user, UUID.randomUUID());
    }

    /**
     * Rotates a refresh token. noRollbackFor makes sure the family revocation on token re-use is
     * committed even though we then reject the request.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw ApiException.unauthorized("Missing refresh token");
        }
        Instant now = Instant.now();
        RefreshToken token = refreshTokens.findByTokenHash(Tokens.sha256Hex(rawRefreshToken))
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));
        if (token.getRevokedAt() != null) {
            int revoked = refreshTokens.revokeFamily(token.getFamilyId(), now);
            log.warn("Refresh token re-use detected for user {}; revoked {} tokens in family", token.getUser().getId(), revoked);
            throw ApiException.unauthorized("Session is no longer valid. Please log in again.");
        }
        if (!token.isActive(now)) {
            throw ApiException.unauthorized("Session expired. Please log in again.");
        }
        User user = token.getUser();
        if (!user.isEnabled()) {
            throw ApiException.unauthorized("Account disabled");
        }
        AuthResult result = issueTokens(user, token.getFamilyId());
        token.setRevokedAt(now);
        token.setReplacedBy(refreshTokens.findByTokenHash(Tokens.sha256Hex(result.refreshToken())).map(RefreshToken::getId).orElse(null));
        return result;
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHash(Tokens.sha256Hex(rawRefreshToken))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), Instant.now()));
    }

    @Transactional
    public void revokeAllSessions(UUID userId) {
        refreshTokens.revokeAllForUser(userId, Instant.now());
    }

    @Scheduled(cron = "0 15 3 * * *")
    @Transactional
    public void purgeExpiredTokens() {
        int deleted = refreshTokens.deleteExpiredBefore(Instant.now().minusSeconds(86_400));
        if (deleted > 0) {
            log.info("Purged {} expired refresh tokens", deleted);
        }
    }

    private AuthResult issueTokens(User user, UUID familyId) {
        String raw = Tokens.randomUrlSafe(48);
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(Tokens.sha256Hex(raw));
        token.setFamilyId(familyId);
        token.setExpiresAt(Instant.now().plus(properties.security().refreshTokenTtl()));
        refreshTokens.saveAndFlush(token);
        AuthResponse response = new AuthResponse(jwtService.issueAccessToken(user), "Bearer",
                jwtService.accessTokenTtlSeconds(), UserMapper.toDto(user));
        return new AuthResult(response, raw);
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
