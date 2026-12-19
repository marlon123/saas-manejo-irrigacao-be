package com.irrigation.domain.model.enums;

/**
 * Sistema de irrigação de um plano de manejo. Define como o tempo de irrigação é obtido:
 * aspersor ({@link #SPRINKLER}) pela razão DH ÷ taxa; pivô central ({@link #CENTER_PIVOT}) pela tabela de lâminas.
 * <p>
 * É independente de {@link IrrigationSystemType}, que é o tipo legado da área e não entra em nenhum cálculo.
 */
public enum ManagementPlanIrrigationSystem {
    SPRINKLER,
    CENTER_PIVOT;

    /**
     * Converte o texto no valor do enum. Sensível a maiúsculas e minúsculas e sem {@code trim}.
     *
     * @throws IllegalArgumentException se o texto for nulo, vazio ou diferente de {@code SPRINKLER} e {@code CENTER_PIVOT}
     */
    public static ManagementPlanIrrigationSystem parse(String value) {
        if ("SPRINKLER".equals(value)) {
            return SPRINKLER;
        }
        if ("CENTER_PIVOT".equals(value)) {
            return CENTER_PIVOT;
        }
        throw new IllegalArgumentException("valor inválido; use SPRINKLER ou CENTER_PIVOT");
    }
}
