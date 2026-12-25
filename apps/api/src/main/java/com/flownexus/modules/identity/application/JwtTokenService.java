package com.flownexus.modules.identity.application;

import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class JwtTokenService {

    private static final String ISSUER = "flownexus-api";
    private static final String AUDIENCE_TENANT = "flownexus-tenant";
    private static final String AUDIENCE_PLATFORM = "flownexus-platform";

    private final String activeKeyId;
    private final SecretKey activeKey;
    private final Map<String, SecretKey> verificationKeys;
    private final long ttlMinutes;

    public JwtTokenService(
            @Value("${flownexus.security.jwt-secret}") String secret,
            @Value("${flownexus.security.access-token-ttl-minutes:30}") long ttlMinutes,
            @Value("${flownexus.security.jwt-key-id:k1}") String activeKeyId,
            @Value("${flownexus.security.jwt-previous-key-id:}") String previousKeyId,
            @Value("${flownexus.security.jwt-previous-secret:}") String previousSecret
    ) {
        this.activeKeyId = (activeKeyId == null || activeKeyId.isBlank()) ? "k1" : activeKeyId.trim();
        this.activeKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        Map<String, SecretKey> keys = new HashMap<>();
        keys.put(this.activeKeyId, this.activeKey);
        if (previousKeyId != null && !previousKeyId.isBlank() && previousSecret != null && !previousSecret.isBlank()) {
            keys.put(previousKeyId.trim(), Keys.hmacShaKeyFor(previousSecret.getBytes(StandardCharsets.UTF_8)));
        }
        this.verificationKeys = Map.copyOf(keys);
        this.ttlMinutes = ttlMinutes;
    }

    public IssuedToken issueTenantToken(
            UUID userId,
            UUID tenantId,
            UUID organizationId,
            String email,
            Collection<String> roles,
            long tokenVersion
    ) {
        return issue(userId, PrincipalScope.TENANT, tenantId, organizationId, email, roles, tokenVersion);
    }

    public IssuedToken issuePlatformToken(
            UUID accountId,
            String email,
            Collection<String> roles,
            long tokenVersion
    ) {
        return issue(accountId, PrincipalScope.PLATFORM, null, null, email, roles, tokenVersion);
    }

    private IssuedToken issue(
            UUID actorId,
            PrincipalScope scope,
            UUID tenantId,
            UUID organizationId,
            String email,
            Collection<String> roles,
            long tokenVersion
    ) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(ttlMinutes, ChronoUnit.MINUTES);
        String jti = UUID.randomUUID().toString();

        String audience = scope == PrincipalScope.PLATFORM ? AUDIENCE_PLATFORM : AUDIENCE_TENANT;
        var builder = Jwts.builder()
                .header().keyId(activeKeyId).and()
                .issuer(ISSUER)
                .audience().add(audience).and()
                .id(jti)
                .subject(actorId.toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .claim("scope", scope.name())
                .claim("email", email)
                .claim("roles", roles)
                .claim("tv", tokenVersion);

        if (tenantId != null) {
            builder.claim("tenantId", tenantId.toString());
        }
        if (organizationId != null) {
            builder.claim("orgId", organizationId.toString());
        }

        return new IssuedToken(builder.signWith(activeKey).compact(), jti, expiresAt);
    }

    public ParsedToken parse(String jwt) {
        Claims claims = Jwts.parser()
                .requireIssuer(ISSUER)
                .clockSkewSeconds(30)
                .keyLocator(header -> {
                    Object kidObj = header.get("kid");
                    if (kidObj == null) {
                        throw new JwtException("Missing JWT key ID (kid)");
                    }
                    SecretKey key = verificationKeys.get(kidObj.toString());
                    if (key == null) {
                        throw new JwtException("Unknown JWT key ID: " + kidObj);
                    }
                    return key;
                })
                .build()
                .parseSignedClaims(jwt)
                .getPayload();

        UUID actorId = UUID.fromString(claims.getSubject());
        PrincipalScope scope = PrincipalScope.valueOf(claims.get("scope", String.class));
        String expectedAudience = scope == PrincipalScope.PLATFORM ? AUDIENCE_PLATFORM : AUDIENCE_TENANT;
        Set<String> audiences = claims.getAudience();
        if (audiences == null || !audiences.contains(expectedAudience)) {
            throw new JwtException("JWT audience mismatch for scope " + scope);
        }

        UUID tenantId = claims.get("tenantId", String.class) != null
                ? UUID.fromString(claims.get("tenantId", String.class))
                : null;
        UUID orgId = claims.get("orgId", String.class) != null
                ? UUID.fromString(claims.get("orgId", String.class))
                : null;
        if (scope == PrincipalScope.TENANT && (tenantId == null || orgId == null)) {
            throw new JwtException("Tenant JWT missing tenantId or orgId claim");
        }
        if (scope == PrincipalScope.PLATFORM && (tenantId != null || orgId != null)) {
            throw new JwtException("Platform JWT must not contain tenantId or orgId claims");
        }
        String email = claims.get("email", String.class);
        long tokenVersion = claims.get("tv", Number.class).longValue();
        @SuppressWarnings("unchecked")
        Collection<String> rawRoles = (Collection<String>) claims.get("roles");
        Set<String> roles = rawRoles == null ? Set.of() : rawRoles.stream().collect(Collectors.toUnmodifiableSet());

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                actorId, scope, tenantId, orgId, email, roles, tokenVersion, claims.getId()
        );
        return new ParsedToken(principal, claims.getExpiration().toInstant());
    }

    public record IssuedToken(String token, String jti, Instant expiresAt) {}

    public record ParsedToken(AuthenticatedPrincipal principal, Instant expiresAt) {}
}
