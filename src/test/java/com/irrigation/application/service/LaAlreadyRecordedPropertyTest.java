package com.irrigation.application.service;

import com.irrigation.domain.model.DailyWaterBalance;
import com.irrigation.domain.model.valueobjects.AvailabilityFactor;
import com.irrigation.domain.model.valueobjects.BulkDensity;
import com.irrigation.domain.model.valueobjects.CycleDay;
import com.irrigation.domain.model.valueobjects.EtpDepth;
import com.irrigation.domain.model.valueobjects.GravimetricWaterContent;
import com.irrigation.domain.model.valueobjects.Kc;
import com.irrigation.domain.model.valueobjects.ManualIrrigationDepth;
import com.irrigation.domain.model.valueobjects.MinIrrigationInterval;
import com.irrigation.domain.model.valueobjects.PrecipitationDepth;
import com.irrigation.domain.model.valueobjects.RootDepth;
import com.irrigation.domain.model.valueobjects.SprinklerRate;
import com.irrigation.domain.waterbalance.CycleContext;
import com.irrigation.domain.waterbalance.WaterBalanceInputs;
import com.irrigation.domain.waterbalance.WaterBalanceResult;
import com.irrigation.support.TestData;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Feature: center-pivot-irrigation-timing, Property 13: Regra do LA já gravado por versão
 *
 * <p>Para qualquer versão {@code major.minor} com {@code major} de 1 a 99, {@code laAlreadyRecorded} é
 * verdadeiro se e somente se {@code major >= 3}; "4.0" mantém a regra do LA imutável.
 *
 * <p><b>Validates: Requirements 8.5, 8.7</b>
 */
class LaAlreadyRecordedPropertyTest {

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private static DailyWaterBalance balanceWithVersion(String version) {
        WaterBalanceInputs inputs = new WaterBalanceInputs(
                new EtpDepth(bd("5.2")), new PrecipitationDepth(bd("1.1")),
                new ManualIrrigationDepth(bd("2.7")),
                new GravimetricWaterContent(bd("30")), new GravimetricWaterContent(bd("15")),
                new BulkDensity(bd("1.2")), new RootDepth(bd("400")), new Kc(bd("0.8")),
                new AvailabilityFactor(bd("0.5")), new SprinklerRate(bd("6")), false, bd("36"),
                new CycleContext(new CycleDay(3), new MinIrrigationInterval(4), 2));
        WaterBalanceResult result = new WaterBalanceResult(
                bd("4.005"), bd("72.0049"), bd("36.1234"), bd("32.6674"), bd("3.456"),
                true, null, bd("0.9933333333"));
        return new DailyWaterBalance(UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 4, 10),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), inputs, result,
                TestData.fixedClock().instant(), "water-balance", version, 1, true);
    }

    @Provide
    Arbitrary<int[]> versions() {
        return Combinators.combine(Arbitraries.integers().between(1, 99), Arbitraries.integers().between(0, 99))
                .as((major, minor) -> new int[] {major, minor});
    }

    @Property(tries = 200)
    void laAlreadyRecordedIffMajorAtLeastThree(@ForAll("versions") int[] version) {
        String text = version[0] + "." + version[1];

        assertThat(WaterBalanceService.laAlreadyRecorded(balanceWithVersion(text)))
                .as("versao %s", text)
                .isEqualTo(version[0] >= 3);
    }

    @Test
    void version4Point0KeepsLaImmutable() {
        assertThat(WaterBalanceService.laAlreadyRecorded(balanceWithVersion("4.0"))).isTrue();
        assertThat(WaterBalanceService.laAlreadyRecorded(balanceWithVersion("3.0"))).isTrue();
        assertThat(WaterBalanceService.laAlreadyRecorded(balanceWithVersion("2.0"))).isFalse();
        assertThat(WaterBalanceService.laAlreadyRecorded(balanceWithVersion("1.0"))).isFalse();
    }
}
