package com.irrigation.infrastructure.security;

import com.irrigation.domain.model.Account;
import com.irrigation.domain.repository.AccountRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Locale;
import java.util.Optional;

/**
 * Carrega a conta pelo identificador de login (Req 1.2): email, se contém {@code @}, ou nome de usuário,
 * sem diferenciar maiúsculas de minúsculas e ignorando espaços nas pontas. Só contas {@code APPROVED}
 * autenticam. Conta inexistente, pendente e rejeitada falham do mesmo jeito; o provedor de autenticação
 * compara um hash fictício nesse caso, para o tempo de resposta não revelar a diferença (Req 1.6).
 */
public class AccountUserDetailsService implements UserDetailsService {

    private final AccountRepository accounts;

    public AccountUserDetailsService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) {
        String normalized = identifier == null ? "" : identifier.strip().toLowerCase(Locale.ROOT);
        Optional<Account> found = normalized.contains("@")
                ? accounts.findHoldingEmail(normalized)
                : accounts.findByUsername(normalized);
        Account account = found.filter(Account::canAuthenticate)
                .orElseThrow(() -> new UsernameNotFoundException("credenciais inválidas"));
        return AccountUserDetails.from(account);
    }
}
