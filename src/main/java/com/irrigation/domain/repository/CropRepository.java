package com.irrigation.domain.repository;

import com.irrigation.domain.model.Crop;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta de repositório para agregados {@link Crop}.
 * Implementada pela camada de infraestrutura com Spring Data JPA.
 *
 * <p>Toda operação é limitada ao proprietário (Req 3.2): uma cultura de outro usuário se comporta como inexistente.
 * Os estágios da cultura herdam o proprietário dela.
 */
public interface CropRepository {

    /**
     * Grava a cultura para o proprietário. Na atualização o proprietário gravado não muda.
     */
    Crop save(Crop crop, UUID ownerId);

    Optional<Crop> findByIdAndOwner(UUID id, UUID ownerId);

    /** Exclui a cultura do proprietário; não faz nada se ela não for dele. */
    void deleteByIdAndOwner(UUID id, UUID ownerId);

    boolean existsByIdAndOwner(UUID id, UUID ownerId);

    /**
     * Lista as culturas do proprietário, paginadas. (Req 2.3)
     */
    List<Crop> findAllByOwner(UUID ownerId, PageRequest pageRequest);

    long countByOwner(UUID ownerId);
}
