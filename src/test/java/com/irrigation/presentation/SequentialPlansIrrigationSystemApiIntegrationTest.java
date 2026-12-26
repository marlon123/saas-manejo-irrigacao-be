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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Planos sequenciais de sistemas diferentes na mesma área (aspersor e pivô central, nas duas ordens), ponta a
 * ponta (metodologia 5.0). O primeiro plano cobre 15 a 17/04/2026 e o segundo começa em 18/04/2026. O primeiro
 * plano fica ativo enquanto os dias 15 a 17 são calculados; depois é desativado e o segundo é ativado (flag
 * {@code active}). Cada plano é uma cadeia independente: o {@code cycleDay} reinicia na troca (1, 2, 3, 1, 2, 3) e
 * a AFDi do primeiro dia do segundo plano volta a CAD x F.
 *
 * <p>Dados comuns: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50 (CAD x F = 20 mm), Kc = 1,0,
 * ETP = 8 mm, P = 0, IM = 0, TR = 1 (recomenda com DH >= 2) e taxa do aspersor de 5 mm/h. Valores calculados à mão:
 * <pre>
 * dia  cycleDay  AFDi  Op1  AFDf  DH  LA
 * 15   1         20    12   12    8   8
 * 16   2         12    4    12    8   8
 * 17   3         12    4    12    8   8
 * 18   1         20    12   12    8   8   (cadeia nova: AFDi = CAD x F; o LA anterior é zerado no cycleDay 1)
 * 19   2         12    4    12    8   8
 * 20   3         12    4    12    8   8
 * </pre>
 * Aspersor: tempo = DH / 5 (8 mm = 1,6 h), sem {@code pivotTiming}. Pivô: DH 8 cai na linha de 25 %, 8,8 mm e
 * 29,76 h, {@code CONFIGURATION_FOUND}.
 *
 * <p><strong>Validates: Requirements 8.3, 8.4, 8.10, 9.12, 12.1, 12.6</strong>
 */
@Tag("integration")
class SequentialPlansIrrigationSystemApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate APR_15 = LocalDate.of(2026, 4, 15);
    private static final LocalDate APR_17 = LocalDate.of(2026, 4, 17);
    private static final LocalDate APR_18 = LocalDate.of(2026, 4, 18);
    private static final int DAYS = 6;
    private static final String PIVOT = "CENTER_PIVOT";
    private static final String SPRINKLER = "SPRINKLER";

    /** DH, LA (= DH, pois IM = 0 e todos os dias recomendam) e cycleDay de cada um dos seis dias. */
    private static final List<String> DH = List.of("8", "8", "8", "8", "8", "8");
    private static final int[] CYCLE_DAY = {1, 2, 3, 1, 2, 3};

    @Autowired
    MockMvc mvc;

    @Test
    void sprinklerPlanFollowedByCenterPivotPlanUsesEachPlansSystemInCalculationAndReprocess() throws Exception {
        runScenario("Aspersor depois pivô", SPRINKLER, PIVOT);
    }

    @Test
    void centerPivotPlanFollowedBySprinklerPlanUsesEachPlansSystemInCalculationAndReprocess() throws Exception {
        runScenario("Pivô depois aspersor", PIVOT, SPRINKLER);
    }

    private void runScenario(String name, String firstSystem, String secondSystem) throws Exception {
        UUID areaId = setUp(name, firstSystem, secondSystem);
        for (int i = 0; i < DAYS; i++) {
            registerDay(areaId, APR_15.plusDays(i));
        }

        // cálculo (201): cada dia usa o sistema do seu plano; o cycleDay reinicia na troca. Antes do dia 18,
        // o usuário desativa o primeiro plano e ativa o segundo.
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = APR_15.plusDays(i);
            if (date.equals(APR_18)) {
                switchActivePlan(areaId, firstSystem, secondSystem);
            }
            assertBody(JsonPath.parse(calculate(areaId, date)), "$", date, firstSystem, secondSystem, 1);
            assertRow(persisted(areaId, date), date, firstSystem, secondSystem, 1);
        }
        assertReads(areaId, firstSystem, secondSystem);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT management_plan_id) FROM daily_water_balance "
                + "WHERE area_id = ? AND is_current", Integer.class, areaId)).isEqualTo(2);

        // LA gravado de cada dia, lido antes do reprocessamento
        BigDecimal[] storedLa = new BigDecimal[DAYS];
        for (int i = 0; i < DAYS; i++) {
            storedLa[i] = (BigDecimal) persisted(areaId, APR_15.plusDays(i)).get("applied_depth");
            assertThat(storedLa[i]).isEqualByComparingTo(DH.get(i));
        }

        // reprocessamento a partir do primeiro dia, atravessando os dois planos
        String reprocessJson = mvc.perform(post(base(areaId) + "/reprocess")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"" + APR_15 + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        DocumentContext reprocessed = JsonPath.parse(reprocessJson);
        assertThat((Integer) reprocessed.read("$.length()")).isEqualTo(DAYS);
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = LocalDate.parse(reprocessed.read("$[" + i + "].date"));
            assertBody(reprocessed, "$[" + i + "]", date, firstSystem, secondSystem, 2);
        }
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = APR_15.plusDays(i);
            Map<String, Object> current = persisted(areaId, date);
            assertRow(current, date, firstSystem, secondSystem, 2);
            assertRow(revisionRow(areaId, date, 1), date, firstSystem, secondSystem, 1);
            // o LA gravado é preservado entre as revisões
            assertThat((BigDecimal) current.get("applied_depth")).isEqualByComparingTo(storedLa[i]);
        }
        assertReads(areaId, firstSystem, secondSystem);
    }

    private void assertReads(UUID areaId, String firstSystem, String secondSystem) throws Exception {
        int revision = ((Number) jdbc.queryForObject("SELECT max(revision) FROM daily_water_balance "
                + "WHERE area_id = ?", Number.class, areaId)).intValue();
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = APR_15.plusDays(i);
            assertBody(JsonPath.parse(getBody(base(areaId) + "/" + date)), "$", date, firstSystem, secondSystem,
                    revision);
        }
        DocumentContext list = JsonPath.parse(getBody(base(areaId)));
        assertThat((Integer) list.read("$.content.length()")).isEqualTo(DAYS);
        for (int i = 0; i < DAYS; i++) {
            LocalDate date = LocalDate.parse(list.read("$.content[" + i + "].date"));
            assertBody(list, "$.content[" + i + "]", date, firstSystem, secondSystem, revision);
        }
    }

    private static int index(LocalDate date) {
        return (int) ChronoUnit.DAYS.between(APR_15, date);
    }

    private static String systemOf(LocalDate date, String firstSystem, String secondSystem) {
        return date.isBefore(APR_18) ? firstSystem : secondSystem;
    }

    /** Tempo de funcionamento esperado: aspersor = DH / 5; pivô = tempo de uma volta da linha da tabela. */
    private static BigDecimal expectedHours(String system, String dh) {
        if (SPRINKLER.equals(system)) {
            return "16".equals(dh) ? new BigDecimal("3.2") : new BigDecimal("1.6");
        }
        return "16".equals(dh) ? new BigDecimal("74.40") : new BigDecimal("29.76");
    }

    private void assertBody(DocumentContext json, String p, LocalDate date, String firstSystem, String secondSystem,
                            int revision) {
        int i = index(date);
        String system = systemOf(date, firstSystem, secondSystem);
        String dh = DH.get(i);
        assertThat((String) json.read(p + ".date")).isEqualTo(date.toString());
        assertThat((String) json.read(p + ".control.methodologyVersion")).isEqualTo("5.0");
        assertThat((Integer) json.read(p + ".control.revision")).as("revisão de %s", date).isEqualTo(revision);
        assertThat((String) json.read(p + ".inputs.irrigationSystem")).as("irrigationSystem de %s", date)
                .isEqualTo(system);
        assertThat((Integer) json.read(p + ".cycleDay")).as("cycleDay de %s", date).isEqualTo(CYCLE_DAY[i]);
        assertThat(dec(json, p + ".results.waterDeficitMm")).as("DH de %s", date).isEqualByComparingTo(dh);
        assertThat((Boolean) json.read(p + ".results.irrigationRecommended")).as("recomendação de %s", date)
                .isTrue();
        BigDecimal hours = expectedHours(system, dh);
        assertThat(dec(json, p + ".results.operatingTime.hours")).as("operatingTime de %s", date)
                .isEqualByComparingTo(hours);
        if (SPRINKLER.equals(system)) {
            assertThat((Object) json.read(p + ".results.pivotTiming")).as("pivotTiming de %s", date).isNull();
        } else {
            boolean sixteen = "16".equals(dh);
            assertThat((String) json.read(p + ".results.pivotTiming.status")).isEqualTo("CONFIGURATION_FOUND");
            assertThat((Integer) json.read(p + ".results.pivotTiming.speedPercent")).isEqualTo(sixteen ? 10 : 25);
            assertThat(dec(json, p + ".results.pivotTiming.depthMm"))
                    .isEqualByComparingTo(sixteen ? "22.0" : "8.8");
            assertThat(dec(json, p + ".results.pivotTiming.lapTimeHours")).isEqualByComparingTo(hours);
        }
    }

    private void assertRow(Map<String, Object> db, LocalDate date, String firstSystem, String secondSystem,
                           int revision) {
        int i = index(date);
        String system = systemOf(date, firstSystem, secondSystem);
        String dh = DH.get(i);
        assertThat(db.get("revision")).isEqualTo(revision);
        assertThat(db.get("methodology_version")).isEqualTo("5.0");
        assertThat(db.get("irrigation_system")).as("irrigation_system de %s", date).isEqualTo(system);
        assertThat(db.get("cycle_day")).as("cycle_day de %s", date).isEqualTo(CYCLE_DAY[i]);
        assertThat((BigDecimal) db.get("water_deficit_mm")).isEqualByComparingTo(dh);
        assertThat((BigDecimal) db.get("applied_depth")).isEqualByComparingTo(dh);
        assertThat((BigDecimal) db.get("operating_time_hours")).isEqualByComparingTo(expectedHours(system, dh));
        if (SPRINKLER.equals(system)) {
            assertThat(db.get("pivot_timing_status")).isNull();
            assertThat(db.get("pivot_speed_percent")).isNull();
            assertThat(db.get("pivot_depth_mm")).isNull();
            assertThat(db.get("pivot_lap_time_hours")).isNull();
        } else {
            assertThat(db.get("pivot_timing_status")).isEqualTo("CONFIGURATION_FOUND");
            assertThat(db.get("pivot_speed_percent")).isEqualTo("16".equals(dh) ? 10 : 25);
            assertThat((BigDecimal) db.get("pivot_lap_time_hours")).isEqualByComparingTo(expectedHours(system, dh));
        }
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

    private Map<String, Object> persisted(UUID areaId, LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }

    private Map<String, Object> revisionRow(UUID areaId, LocalDate date, int revision) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND revision = ?", areaId, Date.valueOf(date), revision);
    }

    /** Solo, cultura, área e dois planos sequenciais (15 a 17/04 e a partir de 18/04), com os dados comuns. */
    private UUID setUp(String name, String firstSystem, String secondSystem) throws Exception {
        UUID soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        UUID cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        UUID areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
        this.cropId = cropId;
        this.soilId = soilId;
        firstPlanId = create("/api/v1/areas/" + areaId + "/management-plans",
                planBody(cropId, soilId, APR_15, APR_17, firstSystem, true));
        secondPlanId = create("/api/v1/areas/" + areaId + "/management-plans",
                planBody(cropId, soilId, APR_18, null, secondSystem, false));
        return areaId;
    }

    private UUID cropId;
    private UUID soilId;
    private UUID firstPlanId;
    private UUID secondPlanId;

    /** Desativa o primeiro plano e ativa o segundo (PUT de cada plano). */
    private void switchActivePlan(UUID areaId, String firstSystem, String secondSystem) throws Exception {
        String plans = "/api/v1/areas/" + areaId + "/management-plans/";
        mvc.perform(put(plans + firstPlanId).contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(cropId, soilId, APR_15, APR_17, firstSystem, false)))
                .andExpect(status().isOk());
        mvc.perform(put(plans + secondPlanId).contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(cropId, soilId, APR_18, null, secondSystem, true)))
                .andExpect(status().isOk());
    }

    private static String planBody(UUID cropId, UUID soilId, LocalDate start, LocalDate end, String system,
                                   boolean active) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + start + "\","
                + "\"endDate\":\"" + (end == null ? "2999-12-31" : end) + "\",\"active\":" + active + ","
                + "\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":1,"
                + "\"irrigationSystem\":\"" + system + "\"}";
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
