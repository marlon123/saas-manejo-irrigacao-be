package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Troca do {@code irrigationSystem} de um plano entre dois cálculos da mesma área, ponta a ponta: o balanço já gravado
 * permanece idêntico (corpo e linha, inclusive {@code inputs.irrigationSystem} e {@code operatingTime}), o cálculo
 * seguinte usa e grava o novo tipo, e só o reprocessamento regrava os dias anteriores (revisão 2 com o novo tipo,
 * revisão 1 com o antigo).
 *
 * <p>Dados comuns (os mesmos de {@link PivotTimingApiIntegrationTest}): CAD = 40 mm, F = 0,50, ETP = 8 mm, P = 0,
 * IM = 0, taxa do aspersor de 5 mm/h, TR = 4, plano começando em 15/04/2026. O DH é 8, 16, 8, 16, 8 (recomenda nos
 * dias de DH 16). No aspersor o DH 16 dá 3,2 h e sem pivotTiming; no pivô dá a linha de 10 %, 22,0 mm e 74,40 h com
 * {@code CONFIGURATION_FOUND}. A troca ocorre depois do dia 17/04 e o dia 18/04 é calculado com o novo tipo.
 *
 * <p><strong>Validates: Requirements 8.8, 10.7, 9.11, 9.17, 12.6, 12.7</strong>
 */
@Tag("integration")
class PlanIrrigationSystemSwitchApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);
    private static final String PIVOT = "CENTER_PIVOT";
    private static final String SPRINKLER = "SPRINKLER";
    private static final String[] DH = {"8", "16", "8", "16", "8"};
    private static final boolean[] RECOMMENDED = {false, true, false, true, false};

    @Autowired
    MockMvc mvc;

    private record Setup(UUID areaId, UUID cropId, UUID soilId, UUID planId) {
    }

    @Test
    void switchingFromSprinklerToCenterPivotKeepsStoredDaysAndOnlyReprocessingRewritesThem() throws Exception {
        runSwitch("Troca aspersor para pivô", SPRINKLER, PIVOT);
    }

    @Test
    void switchingFromCenterPivotToSprinklerKeepsStoredDaysAndOnlyReprocessingRewritesThem() throws Exception {
        runSwitch("Troca pivô para aspersor", PIVOT, SPRINKLER);
    }

    private void runSwitch(String name, String from, String to) throws Exception {
        Setup s = setUp(name, from);
        for (int i = 0; i < 5; i++) {
            registerDay(s.areaId(), APR_15.plusDays(i));
        }

        // dias 15 a 17/04 com o sistema anterior
        for (int i = 0; i < 3; i++) {
            LocalDate date = APR_15.plusDays(i);
            assertBody(JsonPath.parse(calculate(s.areaId(), date)), "$", date, from, i);
            assertRow(persisted(s.areaId(), date), from, i, 1);
        }
        List<String> bodiesBefore = new ArrayList<>();
        List<Map<String, Object>> rowsBefore = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            bodiesBefore.add(getBody(base(s.areaId()) + "/" + APR_15.plusDays(i)));
            rowsBefore.add(persisted(s.areaId(), APR_15.plusDays(i)));
        }

        // troca do sistema do plano (PUT)
        mvc.perform(put("/api/v1/areas/" + s.areaId() + "/management-plans/" + s.planId())
                        .contentType(MediaType.APPLICATION_JSON).content(planBody(s, to)))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT irrigation_system FROM management_plans WHERE id = ?", String.class,
                s.planId())).isEqualTo(to);

        // o balanço já gravado permanece idêntico (corpo e linha), com o sistema anterior
        for (int i = 0; i < 3; i++) {
            LocalDate date = APR_15.plusDays(i);
            String body = getBody(base(s.areaId()) + "/" + date);
            assertThat(body).as("corpo de %s depois da troca", date).isEqualTo(bodiesBefore.get(i));
            assertBody(JsonPath.parse(body), "$", date, from, i);
            assertThat(persisted(s.areaId(), date)).as("linha de %s depois da troca", date)
                    .isEqualTo(rowsBefore.get(i));
        }
        assertThat(count(s.areaId(), "")).isEqualTo(3);

        // o cálculo seguinte usa e grava o novo tipo; os dias anteriores seguem intactos
        for (int i = 3; i < 5; i++) {
            LocalDate date = APR_15.plusDays(i);
            assertBody(JsonPath.parse(calculate(s.areaId(), date)), "$", date, to, i);
            assertRow(persisted(s.areaId(), date), to, i, 1);
        }
        for (int i = 0; i < 3; i++) {
            assertThat(persisted(s.areaId(), APR_15.plusDays(i))).isEqualTo(rowsBefore.get(i));
        }
        assertThat(count(s.areaId(), "")).isEqualTo(5);

        // só o reprocessamento regrava os dias anteriores
        String json = mvc.perform(post(base(s.areaId()) + "/reprocess").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + APR_15 + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        DocumentContext reprocessed = JsonPath.parse(json);
        assertThat((Integer) reprocessed.read("$.length()")).isEqualTo(5);
        for (int i = 0; i < 5; i++) {
            LocalDate date = LocalDate.parse(reprocessed.read("$[" + i + "].date"));
            int index = (int) java.time.temporal.ChronoUnit.DAYS.between(APR_15, date);
            assertThat((Integer) reprocessed.read("$[" + i + "].control.revision")).isEqualTo(2);
            assertBody(reprocessed, "$[" + i + "]", date, to, index);
        }

        for (int i = 0; i < 5; i++) {
            LocalDate date = APR_15.plusDays(i);
            // revisão corrente: novo tipo
            Map<String, Object> current = persisted(s.areaId(), date);
            assertRow(current, to, i, 2);
            assertBody(JsonPath.parse(getBody(base(s.areaId()) + "/" + date)), "$", date, to, i);
            // revisão não corrente: tipo com que foi calculada (antigo nos dias 15 a 17, novo nos dias 18 e 19)
            Map<String, Object> old = revisionRow(s.areaId(), date, 1);
            assertThat(old.get("is_current")).isEqualTo(false);
            assertRow(old, i < 3 ? from : to, i, 1);
            if (i < 3) {
                // só is_current muda: o restante da linha é o que foi gravado antes da troca
                Map<String, Object> expected = new java.util.HashMap<>(rowsBefore.get(i));
                expected.put("is_current", false);
                assertThat(old).as("revisão 1 de %s permanece como gravada", date).isEqualTo(expected);
            }
        }
        assertThat(count(s.areaId(), "AND is_current")).isEqualTo(5);
        assertThat(count(s.areaId(), "AND NOT is_current")).isEqualTo(5);

        // a listagem devolve só as revisões correntes, com o novo tipo
        DocumentContext list = JsonPath.parse(getBody(base(s.areaId())));
        assertThat((Integer) list.read("$.content.length()")).isEqualTo(5);
        for (int i = 0; i < 5; i++) {
            LocalDate date = LocalDate.parse(list.read("$.content[" + i + "].date"));
            int index = (int) java.time.temporal.ChronoUnit.DAYS.between(APR_15, date);
            assertBody(list, "$.content[" + i + "]", date, to, index);
        }
    }

    // ---------------------------------------------------------------- conferências

    /** Expectativa do dia de índice {@code i} (DH, recomendação, tempo e pivotTiming) para o sistema dado. */
    private void assertBody(DocumentContext json, String p, LocalDate date, String system, int i) {
        assertThat((String) json.read(p + ".date")).isEqualTo(date.toString());
        assertThat((String) json.read(p + ".control.methodologyVersion")).isEqualTo("5.0");
        assertThat((String) json.read(p + ".inputs.irrigationSystem")).as("irrigationSystem de %s", date)
                .isEqualTo(system);
        assertThat(dec(json, p + ".results.waterDeficitMm")).as("DH de %s", date).isEqualByComparingTo(DH[i]);
        assertThat((Boolean) json.read(p + ".results.irrigationRecommended")).as("recomendação de %s", date)
                .isEqualTo(RECOMMENDED[i]);
        assertThat(dec(json, p + ".results.operatingTime.hours")).as("operatingTime de %s", date)
                .isEqualByComparingTo(hours(system, i));
        if (RECOMMENDED[i] && PIVOT.equals(system)) {
            assertThat((String) json.read(p + ".results.pivotTiming.status")).isEqualTo("CONFIGURATION_FOUND");
            assertThat((Integer) json.read(p + ".results.pivotTiming.speedPercent")).isEqualTo(10);
            assertThat(dec(json, p + ".results.pivotTiming.depthMm")).isEqualByComparingTo("22.0");
            assertThat(dec(json, p + ".results.pivotTiming.lapTimeHours")).isEqualByComparingTo("74.40");
        } else {
            assertThat((Object) json.read(p + ".results.pivotTiming")).as("pivotTiming de %s", date).isNull();
        }
    }

    private void assertRow(Map<String, Object> db, String system, int i, int revision) {
        assertThat(db.get("revision")).isEqualTo(revision);
        assertThat(db.get("methodology_version")).isEqualTo("5.0");
        assertThat(db.get("irrigation_system")).isEqualTo(system);
        assertThat((BigDecimal) db.get("water_deficit_mm")).isEqualByComparingTo(DH[i]);
        assertThat(db.get("irrigation_recommended")).isEqualTo(RECOMMENDED[i]);
        assertThat((BigDecimal) db.get("operating_time_hours")).isEqualByComparingTo(hours(system, i));
        if (RECOMMENDED[i] && PIVOT.equals(system)) {
            assertThat(db.get("pivot_timing_status")).isEqualTo("CONFIGURATION_FOUND");
            assertThat(db.get("pivot_speed_percent")).isEqualTo(10);
            assertThat((BigDecimal) db.get("pivot_depth_mm")).isEqualByComparingTo("22.0");
            assertThat((BigDecimal) db.get("pivot_lap_time_hours")).isEqualByComparingTo("74.40");
        } else {
            assertThat(db.get("pivot_timing_status")).isNull();
            assertThat(db.get("pivot_speed_percent")).isNull();
            assertThat(db.get("pivot_depth_mm")).isNull();
            assertThat(db.get("pivot_lap_time_hours")).isNull();
        }
    }

    private static String hours(String system, int i) {
        if (!RECOMMENDED[i]) {
            return "0";
        }
        return PIVOT.equals(system) ? "74.40" : "3.2";
    }

    // ---------------------------------------------------------------- auxiliares

    private static String base(UUID areaId) {
        return "/api/v1/areas/" + areaId + "/water-balance";
    }

    private String getBody(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private String calculate(UUID areaId, LocalDate date) throws Exception {
        return mvc.perform(post(base(areaId) + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private static BigDecimal dec(DocumentContext json, String path) {
        return new BigDecimal(json.read(path).toString());
    }

    private int count(UUID areaId, String filter) {
        return jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ? " + filter,
                Integer.class, areaId);
    }

    private Map<String, Object> persisted(UUID areaId, LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }

    private Map<String, Object> revisionRow(UUID areaId, LocalDate date, int revision) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND revision = ?", areaId, Date.valueOf(date), revision);
    }

    private static String planBody(Setup s, String system) {
        return "{\"cropId\":\"" + s.cropId() + "\",\"soilProfileId\":\"" + s.soilId() + "\",\"startDate\":\""
                + APR_15 + "\",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":4,"
                + "\"irrigationSystem\":\"" + system + "\",\"endDate\":\"2999-12-31\",\"active\":true}";
    }

    private Setup setUp(String name, String system) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
        UUID planId = create("/api/v1/areas/" + areaId + "/management-plans",
                planBody(new Setup(areaId, cropId, soilId, null), system));
        return new Setup(areaId, cropId, soilId, planId);
    }

    /** ETP = 8 mm, P = 0 e IM = 0 (dados comuns). */
    private void registerDay(UUID areaId, LocalDate date) throws Exception {
        mvc.perform(post("/api/v1/areas/" + areaId + "/daily-weather").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"etpMm\":8,\"precipitationMm\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/areas/" + areaId + "/manual-irrigation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"manualIrrigationMm\":0}"))
                .andExpect(status().isOk());
    }

    private UUID create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
    }
}
