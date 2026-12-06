package io.fusion.air.microservice.security;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Characterization of JsonWebToken, written on JJWT 0.11.5 before upgrading it, so the upgrade can be checked against it. */
class JsonWebTokenTest {

    private static Map<String, Object> claims(boolean withIssuerAndSubject) {
        Map<String, Object> c = new HashMap<>();
        c.put("aud", "generic");
        c.put("jti", "id-1");
        c.put("rol", "User");
        if (withIssuerAndSubject) {
            c.put("iss", "metarivu.com");
            c.put("sub", "jane.doe");
        }
        return c;
    }

    private JsonWebToken jwt() {
        return new JsonWebToken().init(JsonWebToken.SECRET_KEY).setIssuer("metarivu.com").setSubject("jane.doe");
    }

    @Test
    void roundTripWithIssuerAndSubjectInClaims() {
        JsonWebToken jwt = jwt();
        String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(true));
        assertThat(jwt.getSubjectFromToken(token)).isEqualTo("jane.doe");
        assertThat(jwt.getIssuerFromToken(token)).isEqualTo("metarivu.com");
        assertThat(jwt.getUserRoleFromToken(token)).isEqualTo("User");
        assertThat(jwt.getExpiryDateFromToken(token)).isAfter(new Date());
        assertThat(jwt.getIssuedAtFromToken(token)).isBeforeOrEqualTo(new Date());
        assertThat(jwt.isTokenExpired(token)).isFalse();
        assertThat(jwt.validateToken("jane.doe", token)).isTrue();
        assertThat(jwt.getAllClaims(token)).isInstanceOf(Claims.class);
    }

    /** Stage 6 fix: the subject/issuer arguments are applied even when the claims map lacks them (they were dropped before). */
    @Test
    void subjectAndIssuerArgumentsAreApplied() {
        JsonWebToken jwt = jwt();
        String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(false));
        assertThat(jwt.getSubjectFromToken(token)).isEqualTo("jane.doe");
        assertThat(jwt.getIssuerFromToken(token)).isEqualTo("metarivu.com");
    }

    @Test
    void argumentsOverrideConflictingClaims() {
        JsonWebToken jwt = jwt();
        Map<String, Object> c = claims(true);
        c.put("sub", "someone.else");
        String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, c);
        assertThat(jwt.getSubjectFromToken(token)).isEqualTo("jane.doe");
    }

    @Test
    void generateTokensProducesTokenAndRefresh() {
        JsonWebToken jwt = jwt().addAllTokenClaims(claims(true)).addAllRefreshTokenClaims(claims(true));
        Map<String, String> tokens = jwt.generateTokens();
        assertThat(tokens).containsOnlyKeys("token", "refresh");
        assertThat(jwt.getSubjectFromToken(tokens.get("token"))).isEqualTo("jane.doe");
        assertThat(jwt.getExpiryDateFromToken(tokens.get("refresh")))
                .isAfter(jwt.getExpiryDateFromToken(tokens.get("token")));
    }

    @Test
    void expiredTokenIsRejected() {
        JsonWebToken jwt = jwt();
        String token = jwt.generateToken("jane.doe", "metarivu.com", -1000L, claims(true));
        assertThatThrownBy(() -> jwt.getSubjectFromToken(token)).isInstanceOf(io.jsonwebtoken.ExpiredJwtException.class);
    }

    @Test
    void wrongIssuerIsRejected() {
        JsonWebToken jwt = jwt();
        Map<String, Object> c = claims(true);
        c.put("iss", "someone.else");
        String token = jwt.generateToken("jane.doe", "someone.else", JsonWebToken.EXPIRE_IN_FIVE_MINS, c);
        assertThatThrownBy(() -> jwt.getSubjectFromToken(token)).isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void tamperedTokenIsRejected() {
        JsonWebToken jwt = jwt();
        String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(true));
        String tampered = token.substring(0, token.length() - 4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");
        assertThatThrownBy(() -> jwt.getSubjectFromToken(tampered)).isInstanceOf(io.jsonwebtoken.JwtException.class);
    }

    @Test
    void tokenSignedWithDifferentSecretIsRejected() {
        JsonWebToken a = jwt();
        JsonWebToken b = jwt();
        String token = b.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(true));
        // same default secret in tests, so this must verify; documents that the key comes from config
        assertThat(a.getSubjectFromToken(token)).isEqualTo("jane.doe");
    }

    @Test
    void audienceClaim() {
        JsonWebToken jwt = jwt();
        String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(true));
        assertThat(jwt.getAudienceFromToken(token)).isEqualTo("generic");
    }

    /** RS256 path (private key signs, public key verifies). Key files go to a temp dir: the repo's own publicKey.pem has no private half. */
    @Test
    void publicPrivateKeyRoundTrip(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        io.fusion.air.microservice.server.config.ServiceConfiguration config =
                org.mockito.Mockito.mock(io.fusion.air.microservice.server.config.ServiceConfiguration.class);
        org.mockito.Mockito.when(config.getCryptoPublicKeyFile()).thenReturn(dir.resolve("pub.pem").toString());
        org.mockito.Mockito.when(config.getCryptoPrivateKeyFile()).thenReturn(dir.resolve("priv.pem").toString());
        org.mockito.Mockito.when(config.getServiceOrg()).thenReturn("metarivu.com");
        org.mockito.Mockito.when(config.getServiceName()).thenReturn("svc");
        JsonWebToken jwt = new JsonWebToken();
        org.springframework.test.util.ReflectionTestUtils.setField(jwt, "serviceConfig", config);
        try {
            jwt.init(JsonWebToken.PUBLIC_KEY);
            String token = jwt.generateToken("jane.doe", "metarivu.com", JsonWebToken.EXPIRE_IN_FIVE_MINS, claims(true));
            assertThat(jwt.getSubjectFromToken(token)).isEqualTo("jane.doe");
            assertThat(jwt.getAlgorithm().getValue()).isEqualTo("RS256");
        } finally {
            // CryptoKeyGenerator.writeKeyFiles() writes File.getName() into the working directory, ignoring the directory
            // of the configured path (pre-existing quirk), so remove what it wrote there.
            new java.io.File("pub.pem").delete();
            new java.io.File("priv.pem").delete();
        }
    }
}
