package com.developmentautomation.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public final class InstallationTokenFilter extends OncePerRequestFilter {
    private final byte[] configuredToken;

    public InstallationTokenFilter(@Value("${app.installation-token}") String token) {
        if (token == null || token.length() < 43) {
            throw new IllegalStateException("INSTALLATION_TOKEN must contain at least 256 bits of random data");
        }
        configuredToken = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/internal/agent/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        String authorization = request.getHeader("Authorization");
        if (origin != null || authorization == null || !authorization.startsWith("Bearer ")) {
            reject(response);
            return;
        }
        byte[] provided = authorization.substring(7).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(configuredToken, provided)) {
            reject(response);
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("local-installation", null, java.util.List.of()));
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"Authentication required\"}");
    }
}
