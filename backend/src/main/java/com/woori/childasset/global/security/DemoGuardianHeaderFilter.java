package com.woori.childasset.global.security;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Temporary demo authentication while login (F01/F12~F14) is out of scope. Registered only by
 * {@link com.woori.childasset.global.config.SecurityConfig} under the {@code local} profile.
 * Remove when JWT login is implemented.
 */
public class DemoGuardianHeaderFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Demo-Guardian-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String value = request.getHeader(HEADER);
        if (value != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                String guardianId = UUID.fromString(value.trim()).toString();
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(guardianId, null, List.of()));
            } catch (IllegalArgumentException ignored) {
                // Leave unauthenticated; the entry point answers 401.
            }
        }
        chain.doFilter(request, response);
    }
}
