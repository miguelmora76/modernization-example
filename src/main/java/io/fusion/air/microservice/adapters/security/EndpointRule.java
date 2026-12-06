package io.fusion.air.microservice.adapters.security;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * One endpoint rule of the security filter chain (replaces the old @AuthorizationRequired /
 * @ValidateRefreshToken annotations and the package-based AOP pointcuts).
 *
 * @param matcher which requests the rule covers
 * @param header  header that carries the token (Authorization, or Refresh-Token for the refresh endpoint)
 * @param role    role the token must carry (User / Admin), or null when only a valid token is required
 */
public record EndpointRule(RequestMatcher matcher, String header, String role) {

    public static EndpointRule auth(HttpMethod method, String pattern, String role) {
        return new EndpointRule(PathPatternRequestMatcher.pathPattern(method, pattern),
                JwtAuthorizationFilter.AUTH_TOKEN, role);
    }

    public static EndpointRule refresh(HttpMethod method, String pattern) {
        return new EndpointRule(PathPatternRequestMatcher.pathPattern(method, pattern),
                JwtAuthorizationFilter.REFRESH_TOKEN, null);
    }
}
