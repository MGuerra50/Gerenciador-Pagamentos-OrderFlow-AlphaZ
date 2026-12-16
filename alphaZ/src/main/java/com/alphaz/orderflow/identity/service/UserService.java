package com.alphaz.orderflow.identity.service;

import java.util.Locale;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.alphaz.orderflow.identity.dto.RegisterUserRequest;
import com.alphaz.orderflow.identity.dto.UserResponse;
import com.alphaz.orderflow.identity.entity.User;
import com.alphaz.orderflow.identity.repository.UserRepository;
import com.alphaz.orderflow.shared.exception.ConflictException;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponse register(RegisterUserRequest request) {
        String email = request.email().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("Este e-mail já está cadastrado.");
        }

        User user = new User(request.name(), email, passwordEncoder.encode(request.password()));
        try {
            return UserResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            if (isEmailConflict(exception)) {
                throw new ConflictException("Este e-mail já está cadastrado.");
            }
            throw exception;
        }
    }

    private boolean isEmailConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uk_users_email".equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID id) {
        return userRepository.findById(id).filter(User::isEnabled).map(UserResponse::from)
                .orElseThrow(() -> new BadCredentialsException("Credenciais inválidas."));
    }
}
