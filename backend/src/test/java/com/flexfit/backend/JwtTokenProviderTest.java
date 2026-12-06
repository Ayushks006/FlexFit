package com.flexfit.backend;

import com.flexfit.backend.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenProviderTest {

    private JwtTokenProvider tokenProvider;
    private final String secret = "test_super_secret_key_at_least_32_bytes_long_1234567890";
    private final long expirationMs = 3600000; // 1 hour

    @BeforeEach
    void setUp() {
        tokenProvider = new JwtTokenProvider(secret, expirationMs);
    }

    @Test
    @DisplayName("generateToken produces a valid signed JWT containing username and userId")
    void testGenerateAndValidateToken() {
        String token = tokenProvider.generateToken("member1", 101L, "ROLE_USER");

        assertNotNull(token);
        assertTrue(tokenProvider.validateToken(token));
        assertEquals("member1", tokenProvider.getUsernameFromToken(token));
        assertEquals(101L, tokenProvider.getUserIdFromToken(token));
    }

    @Test
    @DisplayName("validateToken returns false for corrupted or tampered token")
    void testTamperedTokenRejection() {
        String token = tokenProvider.generateToken("member1", 101L, "ROLE_USER");
        String tamperedToken = token + "xyz";

        assertFalse(tokenProvider.validateToken(tamperedToken));
    }

    @Test
    @DisplayName("validateToken returns false deterministically once Clock passes token expiration")
    void testExpiredTokenRejection() {
        Instant issuedAt = Instant.parse("2026-01-01T12:00:00Z");
        Clock issueClock = Clock.fixed(issuedAt, ZoneOffset.UTC);
        JwtTokenProvider issuer = new JwtTokenProvider(secret, 60_000L, issueClock);
        String token = issuer.generateToken("member1", 101L, "ROLE_USER");

        // Just before expiration (+59s): still valid
        JwtTokenProvider beforeExpiry = new JwtTokenProvider(
                secret, 60_000L, Clock.fixed(issuedAt.plusSeconds(59), ZoneOffset.UTC));
        assertTrue(beforeExpiry.validateToken(token));

        // After expiration (+61s): deterministically rejected without Thread.sleep
        JwtTokenProvider afterExpiry = new JwtTokenProvider(
                secret, 60_000L, Clock.fixed(issuedAt.plusSeconds(61), ZoneOffset.UTC));
        assertFalse(afterExpiry.validateToken(token));
    }

    @Test
    @DisplayName("JwtTokenProvider fails startup when secret is missing or weaker than 32 bytes")
    void testMissingOrWeakSecretFailsStartup() {
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider("", expirationMs));
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider("   ", expirationMs));
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider("too_short_secret", expirationMs));
    }
}
