package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates bearer JWT, verifies non-revoked status, active organization status,
 * active user status, and tokenVersion on every request.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenService jwtTokenService;
    private final AuthService authService;

    public JwtAuthenticationFilter(JwtTokenService jwtTokenService, AuthService authService) {
        this.jwtTokenService = jwtTokenService;
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            try {
                JwtTokenService.ParsedToken parsed = jwtTokenService.parse(token);
                AuthenticatedPrincipal principal = parsed.principal();
                if (authService.isPrincipalActive(principal)) {
                    List<GrantedAuthority> authorities = new ArrayList<>();
                    authorities.add(new SimpleGrantedAuthority(
                            principal.isPlatform() ? RoleConstants.SCOPE_PLATFORM : RoleConstants.SCOPE_TENANT
                    ));
                    for (String role : principal.roles()) {
                        authorities.add(new SimpleGrantedAuthority(role));
                    }
                    for (String permission : authService.resolvePermissions(principal)) {
                        authorities.add(new SimpleGrantedAuthority(permission));
                    }
                    var auth = new UsernamePasswordAuthenticationToken(principal, parsed.expiresAt(), authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                    MDC.put("actorId", principal.actorId().toString());
                    if (principal.tenantId() != null) {
                        MDC.put("tenantId", principal.tenantId().toString());
                    }
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
