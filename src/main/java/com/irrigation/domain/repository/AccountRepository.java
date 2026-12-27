package com.irrigation.domain.repository;

import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.AccountStatus;

import java.util.List;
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

    /**
     * Lista contas e solicitações, da mais nova para a mais antiga (desempate estável por id).
     *
     * @param status situação a filtrar, ou nulo para todas
     */
    List<Account> findAllByStatus(AccountStatus status, PageRequest pageRequest);

    /** Total de contas e solicitações na situação (ou de todas, se nula). */
    long countByStatus(AccountStatus status);
}
