package com.projectpilot.services;

import com.projectpilot.dtos.request.Credentials;
import com.projectpilot.dtos.response.Tokens;
import com.projectpilot.entities.UserEntity;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.UserRepository;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Service
@Transactional
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtEncoder jwt) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
    }

    public Tokens register(Credentials input) {
        var user = new UserEntity();
        user.email = input.email().toLowerCase(Locale.ROOT);
        user.passwordHash = passwords.encode(input.password());
        return issue(users.saveAndFlush(user));
    }

    public Tokens login(Credentials input) {
        var user = users.findByEmail(input.email().toLowerCase(Locale.ROOT))
            .orElseThrow(() -> new ApiException(UNAUTHORIZED));
        if (!passwords.matches(input.password(), user.passwordHash)) throw new ApiException(UNAUTHORIZED);
        return issue(user);
    }

    public Tokens refresh(String token) {
        var user = users.findByRefreshHash(hash(token))
            .filter(u -> u.refreshUntil.isAfter(Instant.now()))
            .orElseThrow(() -> new ApiException(UNAUTHORIZED));
        return issue(user);
    }

    private Tokens issue(UserEntity user) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().subject(user.id.toString()).id(UUID.randomUUID().toString())
            .issuedAt(now).expiresAt(now.plusSeconds(900)).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String access = jwt.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refresh = HexFormat.of().formatHex(bytes);
        user.refreshHash = hash(refresh);
        user.refreshUntil = now.plusSeconds(604800);
        return new Tokens(access, refresh, 900);
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
