package com.irrigation.domain.waterbalance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PivotDepthTableTest {

    private static final String[] EXPECTED = {
            "100,2.2,7.44", "95,2.3,7.83", "90,2.4,8.27", "85,2.6,8.75", "80,2.8,9.30",
            "75,2.9,9.92", "70,3.1,10.63", "65,3.4,11.45", "60,3.7,12.40", "55,4.0,13.53",
            "50,4.4,14.88", "45,4.9,16.53", "40,5.5,18.60", "35,6.3,21.26", "30,7.3,24.80",
            "25,8.8,29.76", "20,11.0,37.20", "15,14.7,49.60", "10,22.0,74.40"};

    @Test
    void standardHasNineteenRows() {
        assertThat(PivotDepthTable.standard().rows()).hasSize(19);
    }

    @ParameterizedTest(name = "linha {index}: {0}%")
    @CsvSource({
            "0,100,2.2,7.44", "1,95,2.3,7.83", "2,90,2.4,8.27", "3,85,2.6,8.75", "4,80,2.8,9.30",
            "5,75,2.9,9.92", "6,70,3.1,10.63", "7,65,3.4,11.45", "8,60,3.7,12.40", "9,55,4.0,13.53",
            "10,50,4.4,14.88", "11,45,4.9,16.53", "12,40,5.5,18.60", "13,35,6.3,21.26",
            "14,30,7.3,24.80", "15,25,8.8,29.76", "16,20,11.0,37.20", "17,15,14.7,49.60",
            "18,10,22.0,74.40"})
    void standardRowMatchesRequirement(int index, int speed, String depth, String lap) {
        PivotConfiguration row = PivotDepthTable.standard().rows().get(index);
        assertThat(row.speedPercent()).isEqualTo(speed);
        assertThat(row.depthMm().compareTo(new BigDecimal(depth))).isZero();
        assertThat(row.depthMm().scale()).isEqualTo(new BigDecimal(depth).scale());
        assertThat(row.lapTimeHours().compareTo(new BigDecimal(lap))).isZero();
        assertThat(row.lapTimeHours().scale()).isEqualTo(new BigDecimal(lap).scale());
    }

    @Test
    void expectedArrayCoversNineteenRows() {
        assertThat(EXPECTED).hasSize(19);
    }

    @Test
    void rowsListIsImmutable() {
        List<PivotConfiguration> rows = PivotDepthTable.standard().rows();
        assertThatThrownBy(() -> rows.add(rows.get(0))).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rows.remove(0)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void ofCopiesInputList() {
        List<PivotConfiguration> source = new java.util.ArrayList<>(List.of(
                new PivotConfiguration(100, new BigDecimal("2.2"), new BigDecimal("7.44")),
                new PivotConfiguration(50, new BigDecimal("4.4"), new BigDecimal("14.88"))));
        PivotDepthTable table = PivotDepthTable.of(source);
        source.clear();
        assertThat(table.rows()).hasSize(2);
    }

    @Test
    void maxIsRowNineteen() {
        PivotDepthTable table = PivotDepthTable.standard();
        assertThat(table.max()).isEqualTo(table.rows().get(18));
        assertThat(table.max().speedPercent()).isEqualTo(10);
        assertThat(table.max().depthMm()).isEqualTo(new BigDecimal("22.0"));
        assertThat(table.max().lapTimeHours()).isEqualTo(new BigDecimal("74.40"));
    }

    @Test
    void standardGoesThroughSameValidationAsOf() {
        List<PivotConfiguration> rows = PivotDepthTable.standard().rows();
        assertThat(PivotDepthTable.of(rows).rows()).isEqualTo(rows);
    }

    @Test
    void ofRejectsNullAndEmptyList() {
        assertThatThrownBy(() -> PivotDepthTable.of(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PivotDepthTable.of(List.of())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ofRejectsNonStrictOrder() {
        PivotConfiguration a = new PivotConfiguration(100, new BigDecimal("2.2"), new BigDecimal("7.44"));
        assertThatThrownBy(() -> PivotDepthTable.of(List.of(a, a))).isInstanceOf(IllegalStateException.class);
        PivotConfiguration b = new PivotConfiguration(50, new BigDecimal("4.4"), new BigDecimal("14.88"));
        assertThatThrownBy(() -> PivotDepthTable.of(List.of(b, a))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void configurationRejectsInvalidValues() {
        BigDecimal ok = new BigDecimal("2.2");
        assertThatThrownBy(() -> new PivotConfiguration(0, ok, ok)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(-1, ok, ok)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(10, BigDecimal.ZERO, ok))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(10, new BigDecimal("-1.0"), ok))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(10, ok, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(10, ok, new BigDecimal("-0.01")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PivotConfiguration(10, new BigDecimal("2.25"), ok))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
