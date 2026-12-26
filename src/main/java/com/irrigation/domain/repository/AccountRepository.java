package com.irrigation.domain.repository;

import com.irrigation.domain.model.Account;

import java.util.Optional;
import java.util.UUID;

/**
 * Porta de repositório para o agregado {@link Account}.
 * Implementada pela camada de infraestrutura com Spring Data JPA.
 */
public interface AccountRepository {

    /**
     * Grava a conta (nova ou existente) e confirma na hora.
     *
     * @throws com.irrigation.domain.exception.DuplicateUsernameException se o nome de usuário já existir
     * @throws com.irrigation.domain.exception.DuplicateEmailException    se o email já estiver em solicitação
     *                                                                     pendente ou conta aprovada
     */
    Account save(Account account);

    Optional<Account> findById(UUID id);

    /** Busca pelo nome de usuário, já em minúsculas. */
    Optional<Account> findByUsername(String username);

    /** Busca a conta pendente ou aprovada com o email normalizado (rejeitadas não contam, Req 2.9). */
    Optional<Account> findHoldingEmail(String email);

    boolean existsByUsername(String username);

    boolean existsHoldingEmail(String email);
}
