package com.irrigation.presentation;

import com.irrigation.support.PostgresIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cadeia independente por plano e cálculo pelo plano ativo, via HTTP sobre o PostgreSQL real (spec
 * water-balance-plan-chain-independence, Requisitos 1, 3 e 5).
 *
 * <p>Reproduz o problema relatado no frontend: um plano novo não pode exigir os dias do plano anterior.
 * Dados: CC = 30 %, PMP = 20 %, D = 1,00, Z = 400 mm (CAD = 40 mm), F = 0,50 (CAD x F = 20 mm), Kc = 1,0,
 * ETP = 8 mm, P = 0, IM = 0, TR = 1 e taxa de 5 mm/h. Primeiro dia de qualquer plano: AFDi = 20, Op1 = 12,
 * AFDf = 12, DH = 8.
 */
class PlanChainIndependenceApiIntegrationTest extends PostgresIntegrationTest {

    private static final LocalDate APR_1 = LocalDate.of(2026, 4, 1);
    private static final LocalDate APR_2 = LocalDate.of(2026, 4, 2);
    private static final LocalDate APR_5 = LocalDate.of(2026, 4, 5);
    private static final LocalDate APR_10 = LocalDate.of(2026, 4, 10);
    private static final LocalDate APR_11 = LocalDate.of(2026, 4, 11);
    private static final LocalDate APR_12 = LocalDate.of(2026, 4, 12);
    private static final LocalDate APR_30 = LocalDate.of(2026, 4, 30);
    private static final LocalDate MAY_1 = LocalDate.of(2026, 5, 1);

    @Autowired
    MockMvc mvc;

    private UUID areaId;
    private UUID cropId;
    private UUID soilId;

    @Test
    void newPlanStartsItsOwnChainWithoutTheDaysOfThePreviousPlan() throws Exception {
        setUp("Plano novo sem dias intermediários");
        UUID planA = createPlan(APR_1, APR_30, true);
        for (LocalDate d = APR_1; !d.isAfter(MAY_1); d = d.plusDays(1)) {
            registerDay(d);
        }
        calculate(APR_1, 201);
        calculate(APR_2, 201);

        // o usuário desativa A e cria B, ativo, com período sobreposto ao de A
        updatePlan(planA, APR_1, APR_30, false);
        UUID planB = createPlan(APR_10, APR_30, true);

        // primeiro dia de B: calculado sem os dias 03 a 09/04, com AFDi = CAD x F
        String day10 = body(calculate(APR_10, 201));
        assertThat((Integer) JsonPath.read(day10, "$.cycleDay")).isEqualTo(1);
        assertThat(dec(day10, "$.results.afdInitialMm")).isEqualByComparingTo("20");
        assertThat(dec(day10, "$.results.afdFinalMm")).isEqualByComparingTo("12");
        assertThat(dec(day10, "$.results.waterDeficitMm")).isEqualByComparingTo("8");
        assertThat((String) JsonPath.read(day10, "$.control.methodologyVersion")).isEqualTo("5.0");
        Map<String, Object> row = persisted(APR_10);
        assertThat(row.get("management_plan_id")).isEqualTo(planB);
        assertThat(row.get("first_day_of_first_plan")).isEqualTo(true);

        // lacuna dentro do próprio plano B: 422 com a primeira data sem cálculo e o início de B
        String gap = body(calculate(APR_12, 422));
        assertThat((String) JsonPath.read(gap, "$.detail")).contains(APR_11.toString()).contains(APR_10.toString());

        // dia seguinte do plano B: continua a cadeia de B
        String day11 = body(calculate(APR_11, 201));
        assertThat((Integer) JsonPath.read(day11, "$.cycleDay")).isEqualTo(2);
        assertThat(dec(day11, "$.results.afdInitialMm")).isEqualByComparingTo("12");
    }

    @Test
    void onlyTheActivePlanAndItsPeriodAreUsedInTheCalculation() throws Exception {
        setUp("Somente o plano ativo");
        UUID planA = createPlan(APR_1, APR_30, false);
        for (LocalDate d = APR_1; !d.isAfter(MAY_1); d = d.plusDays(1)) {
            registerDay(d);
        }

        // nenhum plano ativo: 422, mesmo com um plano inativo cobrindo a data
        String none = body(calculate(APR_1, 422));
        assertThat((String) JsonPath.read(none, "$.detail")).contains("plano de manejo ativo");

        updatePlan(planA, APR_1, APR_30, true);
        createPlan(APR_1, MAY_1, false); // inativo e sobreposto: ignorado
        calculate(APR_1, 201);
        assertThat(persisted(APR_1).get("management_plan_id")).isEqualTo(planA);

        // data depois do fim do plano ativo: 422
        String after = body(calculate(MAY_1, 422));
        assertThat((String) JsonPath.read(after, "$.detail")).contains("plano de manejo ativo").contains(planA.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_water_balance WHERE area_id = ?", Integer.class,
                areaId)).isEqualTo(1);
    }

    @Test
    void reprocessUsesThePlanOfEachBalanceEvenWhenItIsInactive() throws Exception {
        setUp("Reprocessa plano inativo");
        UUID planA = createPlan(APR_1, APR_5, true);
        for (LocalDate d = APR_1; !d.isAfter(APR_12); d = d.plusDays(1)) {
            registerDay(d);
        }
        calculate(APR_1, 201);
        calculate(APR_2, 201);
        updatePlan(planA, APR_1, APR_5, false);
        UUID planB = createPlan(APR_10, APR_30, true);
        calculate(APR_10, 201);

        MvcResult result = mvc.perform(post(base() + "/reprocess").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + APR_1 + "\"}"))
                .andExpect(status().isOk()).andReturn();
        String json = body(result);
        assertThat((Integer) JsonPath.read(json, "$.length()")).isEqualTo(3);

        assertThat(persisted(APR_1).get("management_plan_id")).isEqualTo(planA);
        assertThat(persisted(APR_2).get("management_plan_id")).isEqualTo(planA);
        assertThat(persisted(APR_10).get("management_plan_id")).isEqualTo(planB);
        for (LocalDate d : new LocalDate[] {APR_1, APR_2, APR_10}) {
            assertThat(persisted(d).get("revision")).isEqualTo(2);
        }
        // o primeiro dia de cada plano parte de CAD x F
        assertThat((BigDecimal) persisted(APR_1).get("afd_initial_mm")).isEqualByComparingTo("20");
        assertThat((BigDecimal) persisted(APR_10).get("afd_initial_mm")).isEqualByComparingTo("20");
        assertThat((BigDecimal) persisted(APR_2).get("afd_initial_mm")).isEqualByComparingTo("12");
    }

    // ---------------------------------------------------------------- auxiliares

    private void setUp(String name) throws Exception {
        soilId = create("/api/v1/soil-profiles", "{\"soilType\":\"Solo " + name + "\","
                + "\"fieldCapacityGravimetricPct\":30,\"permanentWiltingPointGravimetricPct\":20,"
                + "\"bulkDensity\":1.0}");
        cropId = create("/api/v1/crops", "{\"name\":\"Cultura " + name + "\",\"kc\":1.0,\"rootDepthMm\":400}");
        areaId = create("/api/v1/areas", "{\"name\":\"" + name + "\"}");
    }

    private String plansUrl() {
        return "/api/v1/areas/" + areaId + "/management-plans";
    }

    private String base() {
        return "/api/v1/areas/" + areaId + "/water-balance";
    }

    private String planBody(LocalDate start, LocalDate end, boolean active) {
        return "{\"cropId\":\"" + cropId + "\",\"soilProfileId\":\"" + soilId + "\",\"startDate\":\"" + start
                + "\",\"endDate\":\"" + end + "\",\"active\":" + active
                + ",\"fFactor\":0.50,\"sprinklerRateMmPerHour\":5,\"minIrrigationIntervalDays\":1,"
                + "\"irrigationSystem\":\"SPRINKLER\"}";
    }

    private UUID createPlan(LocalDate start, LocalDate end, boolean active) throws Exception {
        return create(plansUrl(), planBody(start, end, active));
    }

    private void updatePlan(UUID planId, LocalDate start, LocalDate end, boolean active) throws Exception {
        mvc.perform(put(plansUrl() + "/" + planId).contentType(MediaType.APPLICATION_JSON)
                        .content(planBody(start, end, active)))
                .andExpect(status().isOk());
    }

    private MvcResult calculate(LocalDate date, int expectedStatus) throws Exception {
        return mvc.perform(post(base() + "/calculate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\"}"))
                .andExpect(status().is(expectedStatus)).andReturn();
    }

    private void registerDay(LocalDate date) throws Exception {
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

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static BigDecimal dec(String json, String path) {
        return new BigDecimal(JsonPath.read(json, path).toString());
    }

    private Map<String, Object> persisted(LocalDate date) {
        return jdbc.queryForMap("SELECT * FROM daily_water_balance WHERE area_id = ? AND balance_date = ? "
                + "AND is_current", areaId, Date.valueOf(date));
    }
}
