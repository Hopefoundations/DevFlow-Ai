package com.devflow.auth.service;

import com.devflow.auth.domain.Role;
import com.devflow.auth.domain.User;
import com.devflow.config.DevFlowProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/** Issues short-lived, HMAC-signed JWT access tokens. Validation is done by Spring Security. */
@Service
public class JwtService {

    private final JwtEncoder encoder;
    private final DevFlowProperties properties;

    public JwtService(JwtEncoder encoder, DevFlowProperties properties) {
        this.encoder = encoder;
        this.properties = properties;
    }

    public String issueAccessToken(User user) {
        Instant now = Instant.now();
        List<String> roles = user.getRoles().stream().map(Role::getName).sorted().toList();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.security().jwtIssuer())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.security().accessTokenTtl()))
                .claim("email", user.getEmail())
                .claim("roles", roles)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long accessTokenTtlSeconds() {
        return properties.security().accessTokenTtl().toSeconds();
    }
}
