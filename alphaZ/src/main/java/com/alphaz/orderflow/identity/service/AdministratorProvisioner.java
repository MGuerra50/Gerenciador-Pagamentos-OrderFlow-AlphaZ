package com.alphaz.orderflow.identity.service;

import java.util.Locale;

import jakarta.validation.Validator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.entity.User;
import com.alphaz.orderflow.identity.entity.UserRole;
import com.alphaz.orderflow.identity.repository.UserRepository;

@Service
public class AdministratorProvisioner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;
    private final JdbcTemplate jdbc;

    public AdministratorProvisioner(UserRepository userRepository, PasswordEncoder passwordEncoder,
            Validator validator, JdbcTemplate jdbc) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
        this.jdbc = jdbc;
    }

    @Transactional
    public boolean provisionFirstAdministrator(RegisterUserRequest request) {
        if (!validator.validate(request).isEmpty()) {
            throw new IllegalArgumentException("Informe nome, e-mail e senha válidos para o administrador.");
        }
        jdbc.execute("SELECT pg_advisory_xact_lock(68142004001)");
        String email = request.email().toLowerCase(Locale.ROOT);
        var existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            User account = existing.get();
            if (account.getRole() == UserRole.ADMIN && account.isEnabled()
                    && passwordEncoder.matches(request.password(), account.getPasswordHash())) {
                return false;
            }
            throw new IllegalStateException("A conta existente não pode ser alterada por este provisionamento.");
        }
        if (userRepository.existsByRole(UserRole.ADMIN)) {
            throw new IllegalStateException("O primeiro administrador já foi provisionado.");
        }
        userRepository.saveAndFlush(User.administrator(request.name(), email,
                passwordEncoder.encode(request.password())));
        return true;
    }
}
