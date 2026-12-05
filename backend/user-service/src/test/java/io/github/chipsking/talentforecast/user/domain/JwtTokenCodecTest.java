package io.github.chipsking.talentforecast.user.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenCodecTest {

    private static final String SECRET = "talent-forecast-unit-test-jwt-secret-key-256bit";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void ac11ShouldIssueAndVerifyValidJwtClaims() {
        Instant fixedNow = Instant.parse("2026-12-01T08:00:00Z");
        JwtTokenCodec codec = new JwtTokenCodec(SECRET, 3600, objectMapper, Clock.fixed(fixedNow, ZoneOffset.UTC));

        JwtTokenCodec.IssuedToken issued = codec.issue(42L, "sid-abc", 3L);
        JwtTokenCodec.VerifiedClaims verified = codec.verify(issued.token());

        assertThat(verified.userId()).isEqualTo(42L);
        assertThat(verified.sessionId()).isEqualTo("sid-abc");
        assertThat(verified.credentialVersion()).isEqualTo(3L);
        assertThat(verified.expiresAt()).isEqualTo(fixedNow.plusSeconds(3600));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-jwt", "a.b", "a.b.c.d", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.invalidsig"})
    void ac11ShouldRejectMalformedOrTamperedTokens(String badToken) {
        JwtTokenCodec codec = new JwtTokenCodec(SECRET, 3600, objectMapper, Clock.systemUTC());
        assertThatThrownBy(() -> codec.verify(badToken))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus().value()).isEqualTo(401));
    }

    @Test
    void ac11ShouldRejectExpiredToken() {
        Instant t0 = Instant.parse("2026-12-01T08:00:00Z");
        JwtTokenCodec issuer = new JwtTokenCodec(SECRET, 60, objectMapper, Clock.fixed(t0, ZoneOffset.UTC));
        JwtTokenCodec verifier = new JwtTokenCodec(SECRET, 60, objectMapper, Clock.fixed(t0.plusSeconds(61), ZoneOffset.UTC));

        String token = issuer.issue(1L, "sid-exp", 1L).token();
        assertThatThrownBy(() -> verifier.verify(token))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus().value()).isEqualTo(401);
                    assertThat(apiEx.getErrorCode()).isEqualTo("TOKEN_EXPIRED");
                });
    }
}
