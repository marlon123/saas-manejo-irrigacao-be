package com.irrigation.infrastructure.security;

import com.irrigation.application.auth.AuthenticatedUser;
import com.irrigation.application.auth.CurrentUser;
import com.irrigation.application.auth.NotAuthenticatedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

/**
 * Implementa {@link CurrentUser} sobre o {@code SecurityContextHolder}. É o único lugar fora da camada web
 * que lê o contexto de segurança.
 */
public class SecurityContextCurrentUser implements CurrentUser {

    @Override
    public AuthenticatedUser get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountUserDetails principal)) {
            throw new NotAuthenticatedException();
        }
        return new AuthenticatedUser(principal.getId(), principal.getUsername(), principal.getFullName(),
                principal.getEmail(), Set.copyOf(principal.getRoleNames()));
    }
}
