package com.woori.childasset.auth;

import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.error.ErrorCode;
import com.woori.childasset.global.web.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name = "auth.enabled", havingValue = "true")
class AuthController {
    private static final String REFRESH_COOKIE = "child_asset_refresh";

    private final AuthService auth;
    private final CookieCsrfTokenRepository csrfTokens;
    private final boolean secureCookie;

    AuthController(AuthService auth, CookieCsrfTokenRepository csrfTokens,
                   @Value("${AUTH_COOKIE_SECURE:true}") boolean secureCookie) {
        this.auth = auth;
        this.csrfTokens = csrfTokens;
        this.secureCookie = secureCookie;
    }

    @GetMapping("/csrf")
    ResponseEntity<ApiResponse<CsrfResponse>> csrf(CsrfToken token) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(new CsrfResponse(token.getHeaderName(), token.getToken())));
    }

    @PostMapping("/login")
    ResponseEntity<ApiResponse<AuthService.AccessResponse>> login(
            @RequestBody LoginRequest body,
            @CookieValue(name = REFRESH_COOKIE, required = false) String previousRefreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        var result = auth.login(body.email(), body.password(), previousRefreshToken);
        csrfTokens.saveToken(null, request, response);

        return tokenResponse(result);
    }

    @PostMapping("/refresh")
    ResponseEntity<ApiResponse<AuthService.AccessResponse>> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
            HttpServletResponse response) {
        var result = auth.refresh(refreshToken);
        if (result.isEmpty()) {
            response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }
        return tokenResponse(result.get());
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
            HttpServletRequest request,
            HttpServletResponse response) {
        auth.logout(refreshToken);
        csrfTokens.saveToken(null, request, response);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private ResponseEntity<ApiResponse<AuthService.AccessResponse>> tokenResponse(AuthService.TokenResult result) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(result.refreshToken(), result.refreshMaxAge()).toString())
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(result.access()));
    }

    private ResponseCookie refreshCookie(String token, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, token)
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(maxAge)
                .build();
    }

    record LoginRequest(String email, String password) {}

    record CsrfResponse(String headerName, String token) {}
}
