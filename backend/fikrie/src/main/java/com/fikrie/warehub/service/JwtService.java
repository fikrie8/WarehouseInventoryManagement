package com.fikrie.warehub.service;

import com.fikrie.warehub.model.auth.Users;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Function;

import static io.jsonwebtoken.Jwts.claims;

@Service
public class JwtService {

    // Added a volatile cached storage key so the random key stays identical
    // for as long as the application is running, preventing internal reload crashes.
    @Value("${app.jwt.secret-key}")
    private String secretKey;
    private volatile SecretKey runtimeCachedKey = null;
    private static final long EXPIRATION_TIME = 86400000;

    public JwtService() {
    }

    public String generateToken(Users user) {
        Map<String, Object> extraClaims = new HashMap<>();
        extraClaims.put("role", user.getRole());
        extraClaims.put("department", user.getDepartment());
        return Jwts.builder()
                .claims()
                .add(extraClaims)
                .id(String.valueOf(user.getId()))
                .subject(user.getUsername())
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + EXPIRATION_TIME))
                .and()
                .signWith(getKey())
                .compact();
    }

    public String generateRefreshToken(HashMap<String, Object> claims, UserDetails userDetails) {
        return Jwts.builder()
                .claims(claims)
                .subject(userDetails.getUsername())
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + EXPIRATION_TIME))
                .signWith(getKey())
                .compact();
    }

    private SecretKey getKey() {
        if(secretKey != null && !secretKey.trim().equalsIgnoreCase("NONE")) {
            try{
                byte[] keyBytes = Decoders.BASE64.decode(secretKey);
                return Keys.hmacShaKeyFor(keyBytes);
            } catch (IllegalArgumentException e) {
                return Keys.hmacShaKeyFor(secretKey.getBytes());
            }
        }

        // 2. Safe Fallback Mode: Generate a dynamic random key if no environment variable exists
        if (runtimeCachedKey == null) {
            synchronized (this) {
                if (runtimeCachedKey == null) {
                    try {
                        KeyGenerator keyGenerator = KeyGenerator.getInstance("HmacSHA256");
                        runtimeCachedKey = keyGenerator.generateKey();
                    } catch (NoSuchAlgorithmException e) {
                        throw new RuntimeException("Failed to initialize backup security engine", e);
                    }
                }
            }
        }
        return runtimeCachedKey;
    }

    public String extractUsername(String token) { return extractClaim(token, Claims::getSubject); }

    private Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }

    private boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    //For future implementation : For audit logging and messaging
    public String extractUserId(String token) { return extractClaim(token, Claims::getId); }

    public String extractRole(String token) {
        Claims claims = extractAllClaim(token);
        return claims.get("role",String.class);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimResolver) {
        final Claims claims = extractAllClaim(token);
        return claimResolver.apply(claims);
    }

    public Claims extractAllClaim(String token) {
        return Jwts.parser()
                .verifyWith(getKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean validateToken(String token, UserDetails userDetails) {
        final String userName = extractUsername(token);
        return (userName.equals(userDetails.getUsername()) && !isTokenExpired(token));
    }


}
