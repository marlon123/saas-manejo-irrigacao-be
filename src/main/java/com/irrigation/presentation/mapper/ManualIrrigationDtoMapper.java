package com.irrigation.presentation.mapper;

import com.irrigation.application.dto.ManualIrrigationInput;
import com.irrigation.application.dto.ManualIrrigationOutput;
import com.irrigation.presentation.dto.ManualIrrigationRequest;
import com.irrigation.presentation.dto.ManualIrrigationResponse;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ManualIrrigationDtoMapper {

    ManualIrrigationInput toInput(ManualIrrigationRequest request);

    ManualIrrigationResponse toResponse(ManualIrrigationOutput output);
}
