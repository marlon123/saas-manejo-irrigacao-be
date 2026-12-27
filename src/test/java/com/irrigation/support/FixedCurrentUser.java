package com.irrigation.support;

import com.irrigation.application.auth.AuthenticatedUser;
import com.irrigation.application.auth.CurrentUser;
import com.irrigation.infrastructure.security.AccountUserDetails;

import java.util.Set;

/** {@link CurrentUser} fixo num usuário, para os testes unitários dos serviços (classe não final: serve a {@code @Spy}). */
public class FixedCurrentUser implements CurrentUser {

    private final AuthenticatedUser user;

    public FixedCurrentUser(AccountUserDetails details) {
        this.user = new AuthenticatedUser(details.getId(), details.getUsername(), details.getFullName(),
                details.getEmail(), Set.copyOf(details.getRoleNames()));
    }

    @Override
    public AuthenticatedUser get() {
        return user;
    }
}