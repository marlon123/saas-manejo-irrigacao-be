package com.irrigation.domain.waterbalance;

import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Invariantes de {@link CycleContext}: nenhum componente nulo e
 * {@code 0 <= daysSinceReference <= cycleDay − 1}.
 */
class CycleContextTest {

    private static final MinIrrigationInterval TR = new MinIrrigationInterval(4);

    @Test
    @DisplayName("Contexto válido nos limites: 0 e cycleDay − 1")
    void acceptsTheBoundsOfDaysSinceReference() {
        assertThat(new CycleContext(new CycleDay(1), TR, 0).daysSinceReference()).isZero();
        assertThat(new CycleContext(new CycleDay(5), TR, 0).daysSinceReference()).isZero();
        assertThat(new CycleContext(new CycleDay(5), TR, 4).daysSinceReference()).isEqualTo(4);
    }

    @Test
    @DisplayName("daysSinceReference negativo é recusado")
    void rejectsNegativeDaysSinceReference() {
        assertThatThrownBy(() -> new CycleContext(new CycleDay(5), TR, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("daysSinceReference maior que cycleDay − 1 é recusado")
    void rejectsDaysSinceReferenceAboveCycleDayMinusOne() {
        assertThatThrownBy(() -> new CycleContext(new CycleDay(5), TR, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CycleContext(new CycleDay(1), TR, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Componentes nulos são recusados")
    void rejectsNullComponents() {
        assertThatThrownBy(() -> new CycleContext(null, TR, 0)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CycleContext(new CycleDay(1), null, 0))
                .isInstanceOf(NullPointerException.class);
    }
}
