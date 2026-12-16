package com.alphaz.orderflow.identity.repository;

import java.util.UUID;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.alphaz.orderflow.identity.entity.User;
import com.alphaz.orderflow.identity.entity.UserRole;

public interface UserRepository extends JpaRepository<User, UUID> {

    boolean existsByEmail(String email);

    Optional<User> findByEmail(String email);

    boolean existsByRole(UserRole role);
}
