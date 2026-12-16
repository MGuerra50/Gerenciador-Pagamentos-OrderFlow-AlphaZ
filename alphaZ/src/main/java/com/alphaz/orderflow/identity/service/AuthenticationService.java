package com.alphaz.orderflow.identity.service;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;

import com.alphaz.orderflow.identity.dto.LoginRequest;
import com.alphaz.orderflow.identity.dto.LoginResponse;
import com.alphaz.orderflow.identity.security.AccessTokenService;

@Service
public class AuthenticationService {

    private final AuthenticationManager authenticationManager;
    private final AccessTokenService accessTokenService;

    public AuthenticationService(AuthenticationManager authenticationManager, AccessTokenService accessTokenService) {
        this.authenticationManager = authenticationManager;
        this.accessTokenService = accessTokenService;
    }

    public LoginResponse login(LoginRequest request) {
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password());
        var authenticated = authenticationManager.authenticate(credentials);
        return accessTokenService.issue(authenticated);
    }
}
