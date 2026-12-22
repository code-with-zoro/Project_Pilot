package com.projectpilot.config.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;

@Configuration
public class SecurityConfig {
    @Bean
    SecretKey key(@Value("${pilot.jwt-secret}") String secret) {
        byte[] bytes = java.util.Base64.getDecoder().decode(secret);
        if (bytes.length != 32) throw new IllegalArgumentException("Expected a 256-bit signing key");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean JwtDecoder decoder(SecretKey key) {
        return NimbusJwtDecoder.withSecretKey(key).build();
    }

    @Bean JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean PasswordEncoder passwords() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${pilot.origin}") String origin,
                                 @Value("${pilot.webhook-path}") String webhook) throws Exception {
        if (!webhook.matches("(/[A-Za-z0-9_-]+)+") || webhook.startsWith("/api/v1/projects")
                || webhook.startsWith("/api/v1/providers") || webhook.startsWith("/api/v1/integrations"))
            throw new IllegalArgumentException("Choose a dedicated webhook path");
        var cors = new CorsConfiguration();
        if (!origin.isBlank()) cors.setAllowedOrigins(List.of(origin));
        cors.setAllowedMethods(List.of("GET","POST","PATCH","PUT","DELETE"));
        cors.setAllowedHeaders(List.of("Authorization","Content-Type"));
        return http.csrf(c -> c.disable())
            .cors(c -> c.configurationSource(request -> cors))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, webhook,
                    "/api/v1/integrations/handshake", "/api/v1/integrations/heartbeat").permitAll()
                .requestMatchers("/api/v1/auth/**", "/actuator/health", "/swagger-ui/**",
                    "/swagger-ui.html", "/v3/api-docs/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/", "/index.html", "/assets/**", "/pilot.svg").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(r -> r.jwt(j -> {})).build();
    }
}
