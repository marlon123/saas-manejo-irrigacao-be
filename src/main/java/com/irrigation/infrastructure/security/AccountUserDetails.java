package com.irrigation.infrastructure.security;

import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountRole;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Usuário autenticado guardado na sessão. Só contas aprovadas chegam aqui. O hash da senha é apagado depois
 * da autenticação ({@link CredentialsContainer}), então não fica na sessão em memória.
 */
public final class AccountUserDetails implements UserDetails, CredentialsContainer, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final String username;
    private final String fullName;
    private final String email;
    private final List<String> roles;
    private String passwordHash;

    public AccountUserDetails(UUID id, String username, String fullName, String email, String passwordHash,
                              List<String> roles) {
        this.id = id;
        this.username = username;
        this.fullName = fullName;
        this.email = email;
        this.passwordHash = passwordHash;
        this.roles = List.copyOf(roles);
    }

    public static AccountUserDetails from(Account account) {
        List<String> roles = account.getRoles().stream().map(AccountRole::name).sorted().toList();
        return new AccountUserDetails(account.getId(), account.getUsername().value(), account.getFullName(),
                account.getEmail().value(), account.getPasswordHash(), roles);
    }

    public UUID getId() { return id; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public List<String> getRoleNames() { return roles; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public void eraseCredentials() {
        this.passwordHash = null;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AccountUserDetails that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "AccountUserDetails[username=" + username + "]";
    }
}
