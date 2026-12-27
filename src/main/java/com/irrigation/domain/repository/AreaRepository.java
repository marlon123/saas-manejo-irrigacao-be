package com.irrigation.domain.repository;

import com.irrigation.domain.model.Area;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta de repositório para agregados {@link Area}.
 * Implementada pela camada de infraestrutura com Spring Data JPA.
 *
 * <p>Toda operação é limitada ao proprietário (Req 3.2): uma área de outro usuário se comporta como inexistente.
 * O proprietário vem sempre da sessão (porta {@code CurrentUser}), nunca do payload.
 */
public interface AreaRepository {

    /**
     * Grava a área para o proprietário. Na atualização o proprietário gravado não muda.
     */
    Area save(Area area, UUID ownerId);

    Optional<Area> findByIdAndOwner(UUID id, UUID ownerId);

    /** Exclui a área do proprietário; não faz nada se ela não for dele. */
    void deleteByIdAndOwner(UUID id, UUID ownerId);

    boolean existsByIdAndOwner(UUID id, UUID ownerId);

    /**
     * Indica se alguma recomendação referencia a área (Req 1.19). Chamar só depois de confirmar o proprietário.
     */
    boolean isReferencedByRecommendations(UUID areaId);

    /**
     * Lista as áreas do proprietário, paginadas, com ordenação e direção opcionais (Req 1.3-1.5).
     */
    List<Area> findAllByOwner(UUID ownerId, PageRequest pageRequest, String sortBy, String sortDirection);

    long countByOwner(UUID ownerId);
}
