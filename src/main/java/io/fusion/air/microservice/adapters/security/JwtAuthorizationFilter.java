package io.fusion.air.microservice.adapters.security;

import io.fusion.air.microservice.domain.exceptions.*;
import io.fusion.air.microservice.security.JsonWebToken;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;

import static java.lang.invoke.MethodHandles.lookup;
import static org.slf4j.LoggerFactory.getLogger;

/**
 * JWT authorization in the Spring Security filter chain. Replaces the AOP AuthorizeRequestAspect.
 * The first {@link EndpointRule} that matches the request decides what is required; requests that match no
 * rule are public. Tokens are the service's own JWTs (same keys, issuer and claims), validated by
 * {@link JsonWebToken}. Failures are handed to the MVC exception resolvers so ExceptionHandlerAdvice
 * produces the same error codes and bodies as before.
 */
public class JwtAuthorizationFilter extends OncePerRequestFilter {

    private static final Logger log = getLogger(lookup().lookupClass());

    public static final String REFRESH_TOKEN = "Refresh-Token";
    public static final String AUTH_TOKEN    = "Authorization";
    public static final String TX_TOKEN      = "TX-TOKEN";

    public static final String AUTH          = "auth";
    public static final String AUTH_REFRESH  = "refresh";
    public static final String TX_USERS      = "tx-users";

    private final List<EndpointRule> rules;
    private final JsonWebToken jwtUtil;
    private final UserDetailsServiceImpl userDetailsService;
    private final ClaimsManager claimsManager;
    private final HandlerExceptionResolver exceptionResolver;

    public JwtAuthorizationFilter(List<EndpointRule> rules, JsonWebToken jwtUtil, UserDetailsServiceImpl userDetailsService,
                                  ClaimsManager claimsManager, HandlerExceptionResolver exceptionResolver) {
        this.rules = rules;
        this.jwtUtil = jwtUtil;
        this.userDetailsService = userDetailsService;
        this.claimsManager = claimsManager;
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        EndpointRule rule = rules.stream().filter(r -> r.matcher().matches(request)).findFirst().orElse(null);
        if (rule != null) {
            try {
                authorize(rule, request);
            } catch (RuntimeException e) {
                exceptionResolver.resolveException(request, response, null, e);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private void authorize(EndpointRule rule, HttpServletRequest request) {
        long startTime = System.currentTimeMillis();
        String tokenKey = rule.header();
        logTime(startTime, "Validating", request.getRequestURI(), request);
        final String token = getToken(startTime, request.getHeader(tokenKey), request);
        final String user = getUser(startTime, token, request);
        if (user != null) {
            UserDetails userDetails = validateToken(startTime, user, tokenKey, token, rule.role(), request);
            UsernamePasswordAuthenticationToken authorizeToken = new UsernamePasswordAuthenticationToken(
                    userDetails, null, userDetails.getAuthorities());
            authorizeToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authorizeToken);
            logTime(startTime, "SUCCESS", "User Authorized for the request", request);
        }
        validateAndSetClaimsFromTxToken(startTime, user, request.getHeader(TX_TOKEN), request);
    }

    private String getToken(long startTime, String header, HttpServletRequest request) {
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        String msg = "Access Denied: Unable to extract token from Header!";
        logTime(startTime, "ERROR", msg, request);
        throw new JWTTokenExtractionException(msg);
    }

    private String getUser(long startTime, String token, HttpServletRequest request) {
        String msg = null;
        try {
            String user = jwtUtil.getSubjectFromToken(token);
            MDC.put("user", user);
            return user;
        } catch (IllegalArgumentException e) {
            msg = "Access Denied: Unable to get Subject JWT Token Error: " + e.getMessage();
            throw new JWTTokenSubjectException(msg, e);
        } catch (ExpiredJwtException e) {
            msg = "Access Denied: JWT Token has expired Error: " + e.getMessage();
            throw new JWTTokenExpiredException(msg, e);
        } catch (NullPointerException e) {
            msg = "Access Denied: Invalid Token (Null Token) Error: " + e.getMessage();
            throw new JWTUnDefinedException(msg, e);
        } catch (Throwable e) {
            msg = "Access Denied: Error:  " + e.getMessage();
            throw new JWTUnDefinedException(msg, e);
        } finally {
            if (msg != null) {
                logTime(startTime, "ERROR", msg, request);
            }
        }
    }

    private UserDetails validateToken(long startTime, String user, String tokenKey, String token,
                                      String requiredRole, HttpServletRequest request) {
        UserDetails userDetails = userDetailsService.loadUserByUsername(user);
        String msg = null;
        try {
            if (jwtUtil.validateToken(userDetails.getUsername(), token)) {
                String role = jwtUtil.getUserRoleFromToken(token);
                Claims claims = jwtUtil.getAllClaims(token);
                validateTokenType(startTime, user, tokenKey, claims, request);
                log.debug("Role Check required = {} Claims Role = {}", requiredRole, role);
                if (role.trim().equalsIgnoreCase(UserRole.User.toString())
                        && requiredRole != null
                        && requiredRole.equals(UserRole.Admin.toString())) {
                    throw new AuthorizationException("Invalid User Role!");
                }
                return userDetails;
            } else {
                msg = "Auth-Token: Unauthorized Access: Token Validation Failed!";
                throw new AuthorizationException(msg);
            }
        } catch (AuthorizationException e) {
            throw e;
        } catch (Throwable e) {
            msg = "Auth-Token: Unauthorized Access: Error: " + e.getMessage();
            throw new AuthorizationException(msg, e);
        } finally {
            if (msg != null) {
                logTime(startTime, "ERROR", msg, request);
            }
        }
    }

    private void validateTokenType(long startTime, String user, String tokenKey, Claims claims, HttpServletRequest request) {
        String msg = null;
        try {
            if (claims == null) {
                msg = "Invalid Token! No Claims available! " + user;
                throw new AuthorizationException(msg);
            }
            String tokenType = null;
            try {
                tokenType = (String) claims.get("type");
            } catch (Exception ignored) {
            }
            if (tokenType == null) {
                msg = "Invalid Token Type from Claims! " + user;
                throw new AuthorizationException(msg);
            }
            if (tokenKey.equals(AUTH_TOKEN) && !tokenType.equals(AUTH)) {
                msg = "Invalid Auth Token! (" + tokenType + ")  For " + user;
                throw new AuthorizationException(msg);
            } else if (tokenKey.equals(REFRESH_TOKEN) && !tokenType.equals(AUTH_REFRESH)) {
                msg = "Invalid Refresh Token! " + user;
                throw new AuthorizationException(msg);
            }
        } finally {
            if (msg != null) {
                logTime(startTime, "ERROR", msg, request);
            }
        }
    }

    private void validateAndSetClaimsFromTxToken(long startTime, String user, String tokenData, HttpServletRequest request) {
        String token;
        if (tokenData != null && tokenData.startsWith("Bearer ")) {
            token = tokenData.substring(7);
        } else {
            String msg = "TX-Token: Access Denied: Unable to extract TX-Token from Header! " + user;
            logTime(startTime, "ERROR", msg, request);
            throw new JWTTokenExtractionException(msg);
        }
        String msg = null;
        try {
            if (jwtUtil.validateToken(user, token)) {
                Claims claims = jwtUtil.getAllClaims(token);
                String tokenType = null;
                try {
                    tokenType = (String) claims.get("type");
                } catch (Exception ignored) {
                }
                if (tokenType == null) {
                    msg = "Invalid Token Type from Claims! " + user;
                    throw new AuthorizationException(msg);
                }
                if (!tokenType.equals(TX_USERS)) {
                    msg = "Invalid TX Token Type (" + tokenType + ") ! " + user;
                    throw new AuthorizationException(msg);
                }
                claimsManager.setClaims(claims);
                claimsManager.isClaimsInitialized();
                logTime(startTime, "SUCCESS", "TX-Token: User TX Authorized for the request", request);
            } else {
                msg = "TX-Token: Unauthorized Access: Token Validation Failed!";
                throw new AuthorizationException(msg);
            }
        } catch (AuthorizationException e) {
            throw e;
        } catch (Throwable e) {
            msg = "TX-Token: Unauthorized Access: Error: " + e.getMessage();
            throw new AuthorizationException(msg, e);
        } finally {
            if (msg != null) {
                logTime(startTime, "ERROR", msg, request);
            }
        }
    }

    private void logTime(long startTime, String status, String msg, HttpServletRequest request) {
        log.info("2|JF|TIME={} ms|STATUS={}|URI={}|Msg={}", System.currentTimeMillis() - startTime, status,
                request.getRequestURI(), msg);
    }
}
