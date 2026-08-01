package roadmap_ai.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

/**
 * Mirrors backend/config.js (JWT_USER_PASSWORD) + the jwt.sign/jwt.verify
 * calls used in routes/user.js and middleware/user.js.
 *
 * Note: the original jwt.sign({ id }, JWT_USER_PASSWORD) does NOT set an
 * expiration claim, so this does not either - kept identical.
 */
@Component
public class JwtUtil {

    private final SecretKey key;

    public JwtUtil(@Value("${jwt.user.password}") String jwtUserPassword) {
        // jsonwebtoken (HS256) uses the raw secret bytes directly
        byte[] keyBytes = jwtUserPassword.getBytes(StandardCharsets.UTF_8);
        this.key = Keys.hmacShaKeyFor(padTo256Bits(keyBytes));
        this.rawSecret = jwtUserPassword;
    }

    private final String rawSecret;

    // HS256 requires >= 256 bit (32 byte) keys for the java lib; jsonwebtoken (JS) has no such
    // restriction. To keep behavior/secret identical while satisfying the Java library, we derive
    // a 256-bit key deterministically from the raw secret bytes if it's shorter than 32 bytes.
    private byte[] padTo256Bits(byte[] keyBytes) {
        if (keyBytes.length >= 32) {
            return keyBytes;
        }
        byte[] padded = new byte[32];
        for (int i = 0; i < 32; i++) {
            padded[i] = keyBytes[i % keyBytes.length];
        }
        return padded;
    }

    /** Mirrors: jwt.sign({ id: response._id.toString() }, JWT_USER_PASSWORD) */
    public String sign(String id) {
        return Jwts.builder()
                .claim("id", id)
                .signWith(key)
                .compact();
    }

    /** Mirrors: jwt.verify(token, JWT_USER_PASSWORD) -> returns decoded payload, or throws */
    public Claims verify(String token) throws JwtException {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
