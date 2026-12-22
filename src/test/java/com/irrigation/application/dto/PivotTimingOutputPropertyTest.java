package com.irrigation.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.irrigation.application.dto.WaterBalanceOutput.PivotTimingOutput;
import com.irrigation.domain.waterbalance.PivotConfiguration;
import com.irrigation.domain.waterbalance.PivotDepthTable;
import com.irrigation.domain.waterbalance.PivotTimingResult;
import com.irrigation.domain.waterbalance.PivotTimingStatus;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

/**
 * Feature: center-pivot-irrigation-timing, Property 12: Exposição exata na saída
 *
 * <p>**Validates: Requirements 7.3, 7.4**
 */
class PivotTimingOutputPropertyTest {

    /** As 19 linhas com CONFIGURATION_FOUND e a máxima com REIRRIGATION_REQUIRED (20 resultados). */
    private static final List<PivotTimingResult> VALID_RESULTS = validResults();

    private static List<PivotTimingResult> validResults() {
        PivotDepthTable table = PivotDepthTable.standard();
        List<PivotTimingResult> results = new ArrayList<>();
        for (PivotConfiguration row : table.rows()) {
            results.add(new PivotTimingResult(PivotTimingStatus.CONFIGURATION_FOUND, row));
        }
        results.add(new PivotTimingResult(PivotTimingStatus.REIRRIGATION_REQUIRED, table.max()));
        return results;
    }

    @Property(tries = 200)
    void outputExposesStatusAndConfigurationExactly(
            @ForAll @IntRange(min = 0, max = 19) int index) {
        PivotTimingResult result = VALID_RESULTS.get(index);

        PivotTimingOutput output = PivotTimingOutput.from(result);

        assertThat(output).isNotNull();
        assertThat(output.status()).isEqualTo(result.status().name());
        assertThat(output.speedPercent()).isEqualTo(result.configuration().speedPercent());
        assertThat(output.depthMm()).isEqualTo(result.configuration().depthMm());
        assertThat(output.lapTimeHours()).isEqualTo(result.configuration().lapTimeHours());
        // BigDecimal.equals já compara a escala: nenhum arredondamento adicional.
        assertThat(output.depthMm().scale()).isEqualTo(result.configuration().depthMm().scale());
        assertThat(output.lapTimeHours().scale())
                .isEqualTo(result.configuration().lapTimeHours().scale());
    }

    @Property(tries = 100)
    void outputIsNullWhenResultIsNull(@ForAll @IntRange(min = 0, max = 19) int ignored) {
        assertThat(PivotTimingOutput.from(null)).isNull();
    }
}
