package com.irrigation.application.service;

import com.irrigation.domain.exception.ConflictException;
import com.irrigation.domain.exception.DuplicateEmailException;
import com.irrigation.domain.exception.DuplicateUsernameException;
import com.irrigation.domain.model.Account;
import com.irrigation.domain.model.enums.Gender;
import com.irrigation.domain.model.valueobjects.EmailAddress;
import com.irrigation.domain.model.valueobjects.PhoneNumber;
import com.irrigation.domain.model.valueobjects.Username;
import com.irrigation.domain.repository.AccountRepository;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Grava uma solicitação de acesso pendente: normaliza os dados, gera o nome de usuário e tenta de novo
 * com o próximo sufixo livre se outra solicitação ficar com o mesmo nome primeiro (Req 2.5).
 *
 * <p>Não é transacional de propósito: cada gravação do repositório confirma sozinha, e uma gravação
 * que falha por nome repetido não contamina a nova tentativa. Quem chama recebe o mesmo resultado para
 * email novo e para email já cadastrado, para a resposta pública não permitir enumeração (Req 2.6).
 */
@Service
public class PendingAccountRegistrar {

    /** Resultado da tentativa. */
    public enum Outcome {
        CREATED,
        EMAIL_ALREADY_REGISTERED
    }

    static final int MAX_ATTEMPTS = 5;

    private final AccountRepository accounts;

    public PendingAccountRegistrar(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /**
     * @param passwordHash hash já calculado; a senha em texto puro nunca chega aqui
     * @throws IllegalArgumentException se algum dado for inválido
     */
    public Outcome register(String fullName, String email, Gender gender, String phone, String passwordHash) {
        EmailAddress normalizedEmail = EmailAddress.of(email);
        PhoneNumber normalizedPhone = PhoneNumber.of(phone);

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (accounts.existsHoldingEmail(normalizedEmail.value())) {
                return Outcome.EMAIL_ALREADY_REGISTERED;
            }
            Username username = Username.generate(fullName, accounts::existsByUsername);
            Account account = Account.request(UUID.randomUUID(), fullName, normalizedEmail, normalizedPhone,
                    gender, username, passwordHash);
            try {
                accounts.save(account);
                return Outcome.CREATED;
            } catch (DuplicateEmailException e) {
                return Outcome.EMAIL_ALREADY_REGISTERED;
            } catch (DuplicateUsernameException e) {
                // corrida: outro pedido pegou o nome; gera de novo com o próximo sufixo livre
            }
        }
        throw new ConflictException("Não foi possível reservar um nome de usuário. Tente novamente");
    }
}
