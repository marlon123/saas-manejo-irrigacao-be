package com.irrigation.application.dto;

import com.irrigation.domain.model.ManualIrrigation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Representação de saída da irrigação manual (IM) aplicada numa área e data, em mm. */
public record ManualIrrigationOutput(
        UUID id,
        UUID areaId,
        LocalDate date,
        BigDecimal manualIrrigationMm) {

    public static ManualIrrigationOutput from(ManualIrrigation irrigation) {
        return new ManualIrrigationOutput(
                irrigation.getId(),
                irrigation.getAreaId(),
                irrigation.getDate(),
                irrigation.getDepth().value());
    }
}
