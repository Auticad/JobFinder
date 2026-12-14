package com.jobfinder.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Map;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMinutes;

    public JwtService(JwtProperties props) {
        byte[] bytes = props.secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET deve essere lungo almeno 32 caratteri");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expirationMinutes = props.expirationMinutes();
    }

    public String generateToken(String username, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claims(Map.of("role", role))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expirationMinutes, ChronoUnit.MINUTES)))
                .signWith(key)
                .compact();
    }

    public long getExpirationSeconds() {
        return expirationMinutes * 60;
    }

    /** Dati di un token valido. */
    public record TokenInfo(String username, Instant issuedAt) {}

    /** Restituisce username e data di emissione se il token è valido, altrimenti null. */
    public TokenInfo validate(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return new TokenInfo(claims.getSubject(), claims.getIssuedAt() == null ? null : claims.getIssuedAt().toInstant());
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Restituisce lo username se il token è valido, altrimenti null. */
    public String validateAndGetUsername(String token) {
        TokenInfo info = validate(token);
        return info == null ? null : info.username();
    }
}
