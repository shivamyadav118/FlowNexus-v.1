package com.flownexus.modules.identity.application;

import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import io.jsonwebtoken.Claims;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class JwtTokenService {

    private final SecretKey secretKey;
    private final long ttlMinutes;

    public JwtTokenService(
            @Value("${flownexus.security.jwt-secret}") String secret,
            @Value("${flownexus.security.access-token-ttl-minutes:30}") long ttlMinutes
    ) {
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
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

        var builder = Jwts.builder()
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

        return new IssuedToken(builder.signWith(secretKey).compact(), jti, expiresAt);
    }

    public ParsedToken parse(String jwt) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(jwt)
                .getPayload();

        UUID actorId = UUID.fromString(claims.getSubject());
        PrincipalScope scope = PrincipalScope.valueOf(claims.get("scope", String.class));
        UUID tenantId = claims.get("tenantId", String.class) != null
                ? UUID.fromString(claims.get("tenantId", String.class))
                : null;
        UUID orgId = claims.get("orgId", String.class) != null
                ? UUID.fromString(claims.get("orgId", String.class))
                : null;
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
