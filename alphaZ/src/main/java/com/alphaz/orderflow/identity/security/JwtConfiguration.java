package com.alphaz.orderflow.identity.security;

import java.io.IOException;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfiguration {

    @Bean
    public KeyPair jwtKeyPair(JwtProperties properties) throws IOException {
        try (var publicInput = properties.publicKey().getInputStream();
                var privateInput = properties.privateKey().getInputStream()) {
            RSAPublicKey publicKey = RsaKeyConverters.x509().convert(publicInput);
            RSAPrivateKey privateKey = RsaKeyConverters.pkcs8().convert(privateInput);
            if (publicKey == null || privateKey == null || publicKey.getModulus().bitLength() < 2048
                    || !publicKey.getModulus().equals(privateKey.getModulus())) {
                throw new IllegalStateException("As chaves JWT devem formar um par RSA com pelo menos 2048 bits.");
            }
            return new KeyPair(publicKey, privateKey);
        }
    }

    @Bean
    public JwtEncoder jwtEncoder(KeyPair jwtKeyPair) {
        RSAKey key = new RSAKey.Builder((RSAPublicKey) jwtKeyPair.getPublic())
                .privateKey(jwtKeyPair.getPrivate()).keyID("orderflow-local").build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    @Bean
    public JwtDecoder jwtDecoder(KeyPair jwtKeyPair, JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) jwtKeyPair.getPublic())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        var audienceValidator = new JwtClaimValidator<List<String>>("aud",
                audience -> audience != null && audience.contains(properties.audience()));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(30)),
                new JwtIssuerValidator(properties.issuer()), audienceValidator, this::validateRequiredClaims));
        return decoder;
    }

    private OAuth2TokenValidatorResult validateRequiredClaims(Jwt jwt) {
        var invalid = OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token inválido.", null));
        Instant issuedAt = jwt.getIssuedAt();
        Instant expiresAt = jwt.getExpiresAt();
        if (jwt.getSubject() == null || issuedAt == null || expiresAt == null) {
            return invalid;
        }
        try {
            UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException exception) {
            return invalid;
        }
        if (expiresAt.isAfter(issuedAt) && !issuedAt.isAfter(Instant.now().plusSeconds(30))) {
            return OAuth2TokenValidatorResult.success();
        }
        return invalid;
    }
}
