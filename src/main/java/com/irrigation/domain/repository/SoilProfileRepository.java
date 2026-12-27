package com.irrigation.domain.repository;

import com.irrigation.domain.model.SoilProfile;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta de repositório para agregados {@link SoilProfile}.
 * Implementada pela camada de infraestrutura com Spring Data JPA.
 *
 * <p>Toda operação é limitada ao proprietário (Req 3.2): um perfil de solo de outro usuário se comporta como
 * inexistente.
 */
public interface SoilProfileRepository {

    /**
     * Grava o perfil para o proprietário. Na atualização o proprietário gravado não muda.
     */
    SoilProfile save(SoilProfile soilProfile, UUID ownerId);

    Optional<SoilProfile> findByIdAndOwner(UUID id, UUID ownerId);

    /** Exclui o perfil do proprietário; não faz nada se ele não for dele. */
    void deleteByIdAndOwner(UUID id, UUID ownerId);

    boolean existsByIdAndOwner(UUID id, UUID ownerId);

    /**
     * Lista os perfis de solo do proprietário, paginados. (Req 3.3)
     */
    List<SoilProfile> findAllByOwner(UUID ownerId, PageRequest pageRequest);

    long countByOwner(UUID ownerId);
}
